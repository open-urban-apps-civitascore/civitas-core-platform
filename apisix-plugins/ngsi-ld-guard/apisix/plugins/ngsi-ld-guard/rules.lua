--
-- This work and the accompanying materials are made available under the terms of the European
-- Union Public License (EU-PL) 1.2 which is available at
-- https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
--
-- SPDX-License-Identifier: EUPL-1.2
--
-- This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to
-- all the individual contributors:
-- Copyright (c) 2026 Civitas Connect e. V. and others.
--

-- Pure logic of the ngsi-ld-guard plugin. No nginx API is used here, so that the functions can
-- be tested with a plain `resty` call. The plugin (../ngsi-ld-guard.lua) does the I/O.
--
-- D10 (spec epic-295, 11.0, contract C11): OPA decides every rule of the boundary between
-- Datasets (package civitas.ngsild). The functions here parse and normalize requests, check
-- their form and their values, return the facts that OPA needs, and apply the decision (rewrites
-- and response filters). They never decide whether an ID, a type, an attribute, a @context or a
-- target belongs to the Dataset.
--
-- Every check function returns either a result, or `nil, status, reason`. `status` is the HTTP
-- status the plugin answers with; `reason` is a short text without payload data.

local type     = type
local pairs    = pairs
local ipairs   = ipairs
local tostring = tostring
local tonumber = tonumber
local str_sub  = string.sub
local str_find = string.find
local str_lower = string.lower
local str_format = string.format
local tab_insert = table.insert
local tab_sort = table.sort
local tab_concat = table.concat
local floor = math.floor

local _M = {}

_M.NGSI_LD_PREFIX = "urn:ngsi-ld:"
_M.CONTEXT_REL = "http://www.w3.org/ns/json-ld#context"
-- Platform pause marker: a receiverInfo entry of notification.endpoint. Only the config
-- adapter sets or removes it.
_M.PAUSE_KEY = "x-civitas-paused-by-platform"
_M.ERROR_BASE = "https://uri.etsi.org/ngsi-ld/errors/"

-- Array marker. The plugin replaces it with the cjson array metatable, so that an empty array
-- encodes as `[]`. Tests use the default.
_M.array_mt = {}

-- JSON null. The plugin replaces it with cjson.null.
_M.null = setmetatable({}, { __tostring = function() return "null" end })

local function new_array()
    return setmetatable({}, _M.array_mt)
end
_M.new_array = new_array


-- ---------------------------------------------------------------------------------------------
-- Small helpers
-- ---------------------------------------------------------------------------------------------

local function starts_with(s, prefix)
    return type(s) == "string" and str_sub(s, 1, #prefix) == prefix
end
_M.starts_with = starts_with


local function ends_with(s, suffix)
    return #s >= #suffix and str_sub(s, -#suffix) == suffix
end


-- A table is a JSON array when it has the array metatable, or when it is not empty and has only
-- the keys 1..n.
local function is_array(t)
    if type(t) ~= "table" then
        return false
    end
    local mt = getmetatable(t)
    if mt ~= nil and mt == _M.array_mt then
        return true
    end
    local n = 0
    for k in pairs(t) do
        if type(k) ~= "number" then
            return false
        end
        n = n + 1
    end
    if n == 0 then
        return mt ~= nil and mt == _M.array_mt
    end
    return n == #t
end
_M.is_array = is_array


-- Replaces every occurrence of `from` by `to`, without pattern magic.
function _M.replace_plain(s, from, to)
    if type(s) ~= "string" or not from or from == "" or not to then
        return s
    end
    local out, pos = {}, 1
    while true do
        local i, j = str_find(s, from, pos, true)
        if not i then
            break
        end
        out[#out + 1] = str_sub(s, pos, i - 1)
        out[#out + 1] = to
        pos = j + 1
    end
    if pos == 1 then
        return s
    end
    out[#out + 1] = str_sub(s, pos)
    return tab_concat(out)
end


local function split(s, sep)
    local out, pos = {}, 1
    while true do
        local i = str_find(s, sep, pos, true)
        if not i then
            out[#out + 1] = str_sub(s, pos)
            return out
        end
        out[#out + 1] = str_sub(s, pos, i - 1)
        pos = i + #sep
    end
end
_M.split = split


function _M.problem(status, err_type, title, detail)
    return {
        type   = _M.ERROR_BASE .. err_type,
        title  = title,
        status = status,
        detail = detail,
    }
end


-- ---------------------------------------------------------------------------------------------
-- Identifiers (contract section 2)
-- ---------------------------------------------------------------------------------------------

function _M.dataset_prefix(ds)
    return _M.NGSI_LD_PREFIX .. ds .. ":"
end


function _M.has_dataset_prefix(id, ds)
    local prefix = _M.dataset_prefix(ds)
    return type(id) == "string" and #id > #prefix and starts_with(id, prefix)
end


function _M.subscription_prefix(ds)
    return "urn:ngsi-ld:Subscription:" .. ds .. ":"
end


function _M.subscription_owner_prefix(ds, owner)
    return _M.subscription_prefix(ds) .. owner .. ":"
end


-- The owner is part of the subscription ID and is compared as a prefix. It must not contain
-- ':' (an owner "a" must not match the IDs of an owner "a:b"). A logged-in user must not be
-- named "anonymous".
function _M.valid_owner(owner, anonymous)
    if anonymous then
        return owner == "anonymous"
    end
    return type(owner) == "string" and owner ~= "anonymous"
        and #owner <= 255 and owner:match("^[A-Za-z0-9._-]+$") ~= nil
end


local LOCAL_ID_PATTERN = "^[A-Za-z0-9._~-]+$"

function _M.build_subscription_id(ds, owner, local_id)
    return _M.subscription_owner_prefix(ds, owner) .. local_id
end


-- Returns dataset id, owner and local id of a subscription ID of the form of contract C2.
function _M.parse_subscription_id(id)
    if type(id) ~= "string" then
        return nil
    end
    local ds, owner, local_id = id:match(
        "^urn:ngsi%-ld:Subscription:([0-9a-f%-]+):([A-Za-z0-9._-]+):([A-Za-z0-9._~-]+)$")
    if not ds then
        return nil
    end
    return ds, owner, local_id
end


-- ---------------------------------------------------------------------------------------------
-- Path handling
-- ---------------------------------------------------------------------------------------------

-- Whether `s` has the shape of the slug of a named API (portal NamedApiAllowedSlugValidator:
-- lower-case letters and digits, inner hyphens, at most 32 characters). The plugin writes a slug
-- into the public @context URLs, and the broker writes these URLs into the Link header of the
-- notifications (X-2).
local function valid_slug(s)
    return type(s) == "string" and #s <= 32
        and (s:match("^[a-z0-9]$") or s:match("^[a-z0-9][a-z0-9%-]*[a-z0-9]$")) ~= nil
end
_M.valid_slug = valid_slug


-- Checks the decoded, normalized client path and returns the Dataset in the path, the slug and
-- the segments below `/ngsi-ld/v1/`. OPA decides that the Dataset is the one of the route.
function _M.parse_path(uri)
    if type(uri) ~= "string" then
        return nil, 404, "no path"
    end
    if str_find(uri, ";", 1, true) then
        return nil, 400, "path parameters (';') are not allowed"
    end
    -- After the decoding by nginx, a '%' or a '\' can only come from an encoded or a
    -- double-encoded path. Such a path is never valid here.
    if str_find(uri, "[%%\\]") or str_find(uri, "[%z\1-\32\127]") then
        return nil, 400, "the path contains a character that is not allowed"
    end
    local path_ds, slug, rest = uri:match("^/v1/datasets/([^/]+)/([^/]+)/ngsi%-ld/v1(.*)$")
    if not path_ds then
        return nil, 404, "not an NGSI-LD path"
    end
    if not valid_slug(slug) then
        return nil, 404, "not an NGSI-LD path"
    end
    if rest == "" or rest == "/" then
        return nil, 404, "no resource"
    end
    if str_sub(rest, 1, 1) ~= "/" then
        return nil, 404, "not an NGSI-LD path"
    end
    local segs = split(str_sub(rest, 2), "/")
    for _, seg in ipairs(segs) do
        if seg == "" or seg == "." or seg == ".." then
            return nil, 404, "empty or relative path segment"
        end
    end
    return { dataset = path_ds, slug = slug, segs = segs }
end


local BLOCKED = {
    csourceRegistrations = true,
    csourceSubscriptions = true,
    entityMap = true,
    jsonldContexts = true,
    notifications = true,
}

local BATCH_OPS = {
    create = true, upsert = true, update = true, merge = true, delete = true,
}

-- Maps method and path segments to the kind of request. Unknown paths are 404, known paths with
-- another method are 405, blocked endpoints are 403.
function _M.classify(method, segs)
    local s1, n = segs[1], #segs
    -- D1 (AC-3, AC-12): only GET jsonldContexts/{id} is open; the plugin serves it.
    if s1 == "jsonldContexts" and n == 2 and method == "GET" then
        return { kind = "serve_context", id = segs[2] }
    end
    if BLOCKED[s1] then
        return nil, 403, "endpoint " .. s1 .. " is blocked"
    end

    local function m(map)
        local kind = map[method]
        if kind then
            return kind
        end
        return nil, 405, "method not allowed"
    end

    if s1 == "entities" then
        if n == 1 then
            local k, st, r = m({ GET = "query_entities", POST = "create_entity" })
            return k and { kind = k }, st, r
        elseif n == 2 then
            local k, st, r = m({ GET = "retrieve_entity", PUT = "replace_entity",
                                 PATCH = "merge_entity", DELETE = "delete_entity" })
            return k and { kind = k, id = segs[2] }, st, r
        elseif n == 3 and segs[3] == "attrs" then
            local k, st, r = m({ POST = "append_attrs", PATCH = "update_attrs" })
            return k and { kind = k, id = segs[2] }, st, r
        elseif n == 4 and segs[3] == "attrs" then
            local k, st, r = m({ PATCH = "patch_attr", PUT = "replace_attr",
                                 DELETE = "delete_attr" })
            return k and { kind = k, id = segs[2], attr = segs[4] }, st, r
        end
    elseif s1 == "entityOperations" and n == 2 then
        if BATCH_OPS[segs[2]] then
            local k, st, r = m({ POST = "batch" })
            return k and { kind = k, op = segs[2] }, st, r
        elseif segs[2] == "query" then
            local k, st, r = m({ POST = "query_post" })
            return k and { kind = k }, st, r
        end
    elseif (s1 == "types" or s1 == "attributes") and n <= 2 then
        local k, st, r = m({ GET = s1 })
        return k and { kind = k, name = segs[2] }, st, r
    elseif s1 == "temporal" and segs[2] == "entities" and n <= 3 then
        -- The method is checked after the history switch (503 first).
        return { kind = n == 2 and "temporal_query" or "temporal_entity", id = segs[3] }
    elseif s1 == "temporal" and segs[2] == "entityOperations" and segs[3] == "query"
            and n == 3 then
        -- E8: a read through POST, like /entityOperations/query.
        return { kind = "temporal_query_post" }
    elseif s1 == "subscriptions" then
        if n == 1 then
            local k, st, r = m({ GET = "list_subscriptions", POST = "create_subscription" })
            return k and { kind = k }, st, r
        elseif n == 2 then
            local k, st, r = m({ GET = "subscription", PATCH = "subscription",
                                 DELETE = "subscription" })
            return k and { kind = k, id = segs[2] }, st, r
        end
    end
    return nil, 404, "unknown NGSI-LD endpoint"
end


-- ---------------------------------------------------------------------------------------------
-- Query parameters
-- ---------------------------------------------------------------------------------------------

-- `id=a,b`: the list of entity IDs. OPA decides that every ID has the prefix of the Dataset.
function _M.split_ids(value)
    if type(value) ~= "string" or value == "" then
        return nil, 400, "parameter id must be a list of entity IDs"
    end
    local out = new_array()
    for _, id in ipairs(split(value, ",")) do
        out[#out + 1] = id
    end
    return out
end


-- Escapes that mean the same in Java and in POSIX regular expressions and cannot hide a
-- parenthesis or a bracket from this scanner. `\Q...\E`, `\x..`, `\p{..}`, back-references and
-- similar constructs are rejected.
local SAFE_ESCAPES = {}
for c in ("dDwWsS.-:/\\()[]{}|^$*+?_"):gmatch(".") do
    SAFE_ESCAPES[c] = true
end

local MAX_ID_PATTERN = 256

-- Characters with a meaning in a regular expression: the literal start of a pattern ends there.
local REGEX_META = {}
for c in (".[](){}*+?|^$\\"):gmatch(".") do
    REGEX_META[c] = true
end
local QUANTIFIERS = { ["*"] = true, ["+"] = true, ["?"] = true, ["{"] = true }

-- The form of a pattern without its '^' (contract section 5): no control characters, only safe
-- escapes, no alternation, balanced groups, no '(?' other than '(?:', no nested or empty
-- bracket expressions.
local function check_pattern_syntax(rest)
    local n, k, depth, in_bracket, bracket_first = #rest, 1, 0, false, nil
    while k <= n do
        local c = str_sub(rest, k, k)
        if str_find(c, "[%z\1-\31\127]") then
            return nil, 400, "idPattern contains a control character"
        end
        if c == "\\" then
            local e = str_sub(rest, k + 1, k + 1)
            if e == "" or not SAFE_ESCAPES[e] then
                return nil, 400, "idPattern contains an unsupported escape"
            end
            k = k + 2
        elseif in_bracket then
            if c == "[" then
                return nil, 400, "idPattern must not nest bracket expressions"
            elseif c == "&" and str_sub(rest, k + 1, k + 1) == "&" then
                return nil, 400, "idPattern must not use class intersections"
            elseif c == "]" then
                if k == bracket_first then
                    return nil, 400, "idPattern contains an empty bracket expression"
                end
                in_bracket = false
            end
            k = k + 1
        elseif c == "[" then
            in_bracket = true
            k = k + 1
            if str_sub(rest, k, k) == "^" then
                k = k + 1
            end
            bracket_first = k
        elseif c == "]" then
            return nil, 400, "idPattern contains an unbalanced ']'"
        elseif c == "|" then
            return nil, 400, "idPattern must not contain an alternation ('|')"
        elseif c == "(" then
            if str_sub(rest, k + 1, k + 1) == "?" then
                if str_sub(rest, k + 2, k + 2) ~= ":" then
                    return nil, 400, "idPattern must not contain '(?' constructs other than '(?:'"
                end
                k = k + 3
            else
                k = k + 1
            end
            depth = depth + 1
        elseif c == ")" then
            depth = depth - 1
            if depth < 0 then
                return nil, 400, "idPattern contains unbalanced parentheses"
            end
            k = k + 1
        else
            k = k + 1
        end
    end
    if in_bracket then
        return nil, 400, "idPattern contains an unterminated bracket expression"
    end
    if depth ~= 0 then
        return nil, 400, "idPattern contains unbalanced parentheses"
    end
    return true
end


-- Parses an idPattern. Returns { literal, body, positions } or `nil, 400, reason` for a pattern
-- with a wrong form. `literal` is the literal start after '^' ('\:' and '\-' unescaped; a
-- character before a quantifier is not part of it); it is "" without '^'. `positions[k]` is the
-- index in `body` (the pattern without '^') after the k-th literal character. OPA decides that
-- the literal start holds the prefix of the Dataset (AC-11); wrap_id_pattern builds the pattern
-- for the broker.
function _M.parse_id_pattern(pat)
    if type(pat) ~= "string" then
        return nil, 400, "idPattern must be a string"
    end
    if #pat > MAX_ID_PATTERN then
        return nil, 400, "idPattern is too long"
    end
    local anchored = str_sub(pat, 1, 1) == "^"
    local body = anchored and str_sub(pat, 2) or pat
    local ok, st, r = check_pattern_syntax(body)
    if not ok then
        return nil, st, r
    end
    local chars, positions = {}, {}
    if anchored then
        local i = 1
        while i <= #body do
            local c = str_sub(body, i, i)
            if c == "\\" then
                local e = str_sub(body, i + 1, i + 1)
                if e ~= ":" and e ~= "-" then
                    break
                end
                chars[#chars + 1] = e
                i = i + 2
            elseif REGEX_META[c] then
                break
            else
                chars[#chars + 1] = c
                i = i + 1
            end
            positions[#chars] = i - 1
        end
        -- "x*", "x+", "x?" and "x{..}" do not need the x: it is no part of the literal start.
        if #chars > 0 and QUANTIFIERS[str_sub(body, positions[#chars] + 1,
                                                positions[#chars] + 1)] then
            positions[#chars] = nil
            chars[#chars] = nil
        end
    end
    return { literal = tab_concat(chars), body = body, positions = positions }
end


-- The pattern for the broker after OPA allowed it: `^urn:ngsi-ld:<ds>:(?:<rest>)`. Returns nil
-- when the literal start does not hold the prefix (fail closed).
function _M.wrap_id_pattern(parsed, ds)
    local prefix = _M.dataset_prefix(ds)
    if type(parsed) ~= "table" or not starts_with(parsed.literal, prefix) then
        return nil
    end
    local after = parsed.positions[#prefix]
    if not after then
        return nil
    end
    return "^" .. prefix .. "(?:" .. str_sub(parsed.body, after + 1) .. ")"
end


function _M.default_id_pattern(ds)
    return "^" .. _M.dataset_prefix(ds) .. ".*"
end


-- Parameters with a meaning for the boundary must appear at most once.
local SINGLE_PARAMS = { "id", "idPattern", "join", "joinLevel", "options", "format",
                        "count", "limit", "offset", "details", "type" }

local JOIN_VALUES = { flat = true, inline = true, ["@none"] = true }

-- Checks the form of the common parameters (join, joinLevel, repeated keys). Works on a copy and
-- returns it and the joinLevel as a number (OPA compares it with the maximum, AC-42).
function _M.check_common_args(args)
    local out = {}
    for k, v in pairs(args or {}) do
        out[k] = v
    end
    for _, name in ipairs(SINGLE_PARAMS) do
        local v = out[name]
        if type(v) == "table" then
            return nil, 400, "parameter " .. name .. " must appear only once"
        end
        if v == true then
            return nil, 400, "parameter " .. name .. " needs a value"
        end
    end
    if out.entityMap ~= nil then
        return nil, 400, "entity maps are not supported"
    end
    if out.join ~= nil and not JOIN_VALUES[out.join] then
        return nil, 400, "parameter join must be flat, inline or @none"
    end
    local join_level
    if out.joinLevel ~= nil then
        join_level = type(out.joinLevel) == "string" and out.joinLevel:match("^%d+$")
            and tonumber(out.joinLevel)
        if not join_level then
            return nil, 400, "parameter joinLevel must be a non-negative integer"
        end
    end
    local ok, st, r = _M.check_pick_join(out)
    if not ok then
        return nil, st, r
    end
    return out, join_level
end


-- H-1: `pick` and `omit` change the form of linked entities (Scorpio removes their `id`), so the
-- join filter cannot see them. Together with `join` or `joinLevel` they are rejected, in the
-- query and in the body of POST /entityOperations/query (`body`).
function _M.check_pick_join(args, body)
    args = args or {}
    if args.join == nil and args.joinLevel == nil then
        return true
    end
    if args.pick ~= nil or args.omit ~= nil then
        return nil, 400, "pick and omit cannot be used together with join"
    end
    if type(body) == "table" and (body.pick ~= nil or body.omit ~= nil) then
        return nil, 400, "pick and omit cannot be used together with join"
    end
    return true
end


-- Join mode of a request for the response filter (H-1, fail closed): `joined` when the broker
-- can add linked entities (any join or joinLevel), `inline` when it can embed them.
function _M.join_mode(args)
    args = args or {}
    local joined = args.join ~= nil or args.joinLevel ~= nil
    local inline = args.join == "inline"
        or (args.join == nil and args.joinLevel ~= nil)
    return joined, inline
end


-- The scope of a query (GET /entities, GET /temporal/entities): the IDs of `id` and the parsed
-- idPattern. Returns { ids, id_patterns (literal starts), parsed } or `nil, status, reason`.
function _M.query_scope(args)
    local scope = { ids = new_array(), id_patterns = new_array() }
    if args.id ~= nil then
        local ids, st, r = _M.split_ids(args.id)
        if not ids then
            return nil, st, r
        end
        scope.ids = ids
    end
    if args.idPattern ~= nil then
        local parsed, st, r = _M.parse_id_pattern(args.idPattern)
        if not parsed then
            return nil, st, r
        end
        scope.parsed = parsed
        scope.id_patterns[1] = parsed.literal
    end
    return scope
end


-- The query for the broker after OPA allowed `scope`: the wrapped idPattern, or the default
-- pattern of the Dataset when the query has neither id nor idPattern.
function _M.scope_query_args(args, ds, scope)
    if scope and scope.parsed then
        local wrapped = _M.wrap_id_pattern(scope.parsed, ds)
        if not wrapped then
            return nil, 400, "idPattern must start with ^" .. _M.dataset_prefix(ds)
        end
        args.idPattern = wrapped
    elseif args.id == nil then
        args.idPattern = _M.default_id_pattern(ds)
    end
    return args
end


-- `options=keyValues` / `options=simplified` / `format=simplified`.
function _M.is_key_values(args)
    if type(args) ~= "table" then
        return false
    end
    if args.format == "simplified" or args.format == "keyValues" then
        return true
    end
    if type(args.options) == "string" then
        for _, o in ipairs(split(args.options, ",")) do
            if o == "keyValues" or o == "simplified" then
                return true
            end
        end
    end
    return false
end


function _M.has_option(args, name)
    if type(args) ~= "table" or type(args.options) ~= "string" then
        return false
    end
    for _, o in ipairs(split(args.options, ",")) do
        if o == name then
            return true
        end
    end
    return false
end


-- ---------------------------------------------------------------------------------------------
-- Configuration index
-- ---------------------------------------------------------------------------------------------

-- Builds the lookup tables the rules need from the plugin configuration (contract section 3).
function _M.build_index(conf)
    local idx = {
        ds = conf.dataset_id,
        types = {},          -- type name -> { name, context_url, attributes, value_schemas, required }
        type_names = {},     -- in configuration order
        attrs = {},          -- attribute name -> list of { type_name, ngsi, schema }
        core_context = conf.core_context,
        contexts = {},       -- internal @context URLs of the entity types
        context_ids = {},    -- context ID <URN>:<entity type> -> its internal @context URL
        -- names of Relationship attributes (H-1, response filter): per type and of any type
        rels = { by_type = {}, any = {}, known = {} },
        public_base = conf.context_public_base,
        internal_base = conf.context_internal_base,
    }
    -- D1: the config adapter gives the internal form <internal base>/<context ID>, the ID is
    -- <URN of the Data structure version>:<entity type> (V-2). The public form is below a named
    -- API of the Dataset (_M.context_internal).
    local function add_context(url)
        if type(url) ~= "string" or url == "" then
            return
        end
        idx.contexts[url] = true
        local int = idx.internal_base
        if type(int) == "string" and int ~= "" and starts_with(url, int .. "/") then
            local id = str_sub(url, #int + 2)
            if id ~= "" and not str_find(id, "/", 1, true) then
                idx.context_ids[id] = url
            end
        end
    end
    for _, et in ipairs(conf.entity_types or {}) do
        local t = {
            name = et.type,
            context_url = et.context_url,
            attributes = et.attributes or {},
            value_schemas = et.value_schemas or {},
            required = et.required or {},
        }
        idx.types[et.type] = t
        idx.rels.known[et.type] = true
        idx.type_names[#idx.type_names + 1] = et.type
        add_context(et.context_url)
        for name, ngsi in pairs(t.attributes) do
            local list = idx.attrs[name]
            if not list then
                list = {}
                idx.attrs[name] = list
            end
            list[#list + 1] = { type_name = et.type, ngsi = ngsi, schema = t.value_schemas[name] }
            if ngsi == "Relationship" or ngsi == "ListRelationship" then
                idx.rels.any[name] = true
                idx.rels.by_type[et.type] = idx.rels.by_type[et.type] or {}
                idx.rels.by_type[et.type][name] = true
            end
        end
    end
    return idx
end


-- The path of a context below a named API: <slug>/ngsi-ld/v1/jsonldContexts/<context ID> (D1).
local PUBLIC_CONTEXT_PATH = "^([^/?#]+)/ngsi%-ld/v1/jsonldContexts/([^/?#]+)$"

-- The internal form of an accepted @context URL, or nil when the URL is not accepted. Accepted
-- are the core context, the internal URL of an entity type of the Dataset, and the public URL
-- of such a context below any named API of the Dataset:
-- <public base of the Dataset>/<slug>/ngsi-ld/v1/jsonldContexts/<context ID>.
function _M.context_internal(idx, url)
    if type(url) ~= "string" or url == "" then
        return nil
    end
    if url == idx.core_context or idx.contexts[url] then
        return url
    end
    local pub = idx.public_base
    if type(pub) == "string" and pub ~= "" and starts_with(url, pub .. "/") then
        local slug, id = str_sub(url, #pub + 2):match(PUBLIC_CONTEXT_PATH)
        if id and valid_slug(slug) then
            return _M.context_of(idx, id)
        end
    end
    return nil
end


-- Internal form of an accepted context URL (for Scorpio); any other value stays.
function _M.to_internal(idx, url)
    return _M.context_internal(idx, url) or url
end


-- The internal @context URL of a context ID of an entity type of the Dataset, or nil for any
-- other ID (GET jsonldContexts/{id}, AC-12).
function _M.context_of(idx, id)
    if type(id) ~= "string" then
        return nil
    end
    return idx.context_ids[id]
end


-- The public URL of the context with the ID `id` below the named API `slug` of the Dataset.
function _M.public_context_url(idx, slug, id)
    return idx.public_base .. "/" .. slug .. "/ngsi-ld/v1/jsonldContexts/" .. id
end


-- ---------------------------------------------------------------------------------------------
-- @context and Link header
-- ---------------------------------------------------------------------------------------------

-- The URLs of an @context member: a URL or a non-empty list of URLs. Inline contexts are
-- rejected. OPA decides that every URL is a context of the Dataset (D10).
function _M.context_urls(v)
    if type(v) == "string" then
        local out = new_array()
        out[1] = v
        return out
    end
    if type(v) == "table" and is_array(v) and #v > 0 then
        local out = new_array()
        for i, item in ipairs(v) do
            if type(item) ~= "string" then
                return nil, 400, "@context must be a URL or a list of URLs"
            end
            out[i] = item
        end
        return out
    end
    return nil, 400, "@context must be a URL or a list of URLs"
end


-- True when every URL has an internal form. After OPA allowed the URLs this is always true;
-- otherwise the plugin cannot rewrite them and rejects the request (fail closed).
function _M.contexts_mappable(urls, idx)
    for _, url in ipairs(urls or {}) do
        if not _M.context_internal(idx, url) then
            return false
        end
    end
    return true
end


-- Rewrites the @context member (public -> internal form). Returns true when it changed. Only
-- the @context member changes; other strings stay as the client sent them (R-7).
function _M.rewrite_context_member(obj, idx)
    local v = obj["@context"]
    if type(v) == "string" then
        local n = _M.to_internal(idx, v)
        obj["@context"] = n
        return n ~= v
    elseif type(v) == "table" then
        local changed = false
        for i, item in ipairs(v) do
            local n = _M.to_internal(idx, item)
            if n ~= item then
                v[i] = n
                changed = true
            end
        end
        return changed
    end
    return false
end


-- Rewrites the @context member of a body to the internal form: of the object, or of each
-- object of an array (batch). Returns true when something changed.
function _M.internal_contexts(data, idx)
    if type(data) ~= "table" then
        return false
    end
    if not is_array(data) then
        return _M.rewrite_context_member(data, idx)
    end
    local changed = false
    for _, e in ipairs(data) do
        if type(e) == "table" and not is_array(e) and _M.rewrite_context_member(e, idx) then
            changed = true
        end
    end
    return changed
end


-- Splits a Link header at the commas between link values (not inside <...> or quotes).
local function split_link_values(h)
    local out, cur, in_url, in_quote = {}, {}, false, false
    for i = 1, #h do
        local c = str_sub(h, i, i)
        if c == "<" and not in_quote then
            in_url = true
        elseif c == ">" and not in_quote then
            in_url = false
        elseif c == '"' and not in_url then
            in_quote = not in_quote
        end
        if c == "," and not in_url and not in_quote then
            out[#out + 1] = tab_concat(cur)
            cur = {}
        else
            cur[#cur + 1] = c
        end
    end
    out[#out + 1] = tab_concat(cur)
    return out
end


-- Parses the request Link header(s). At most one link value with rel=context is allowed; other
-- link values are dropped. Returns its URL, or false when there is no context link. OPA decides
-- that the URL is a context of the Dataset; the plugin then sends link_value(to_internal(url)).
function _M.parse_link_header(value)
    local values = type(value) == "table" and value or { value }
    local context_url
    for _, h in ipairs(values) do
        if type(h) ~= "string" then
            return nil, 400, "invalid Link header"
        end
        for _, lv in ipairs(split_link_values(h)) do
            if lv:match("^%s*$") == nil then
                local url, params = lv:match("^%s*<([^>]*)>(.*)$")
                if not url then
                    return nil, 400, "invalid Link header"
                end
                local is_context = false
                for p in params:gmatch(";([^;]*)") do
                    local name, val = p:match("^%s*([%w%-]+)%s*=%s*\"?([^\"]*)\"?%s*$")
                    if name and str_lower(name) == "rel" then
                        for rel in val:gmatch("%S+") do
                            if rel == _M.CONTEXT_REL then
                                is_context = true
                            end
                        end
                    end
                end
                if is_context then
                    if context_url then
                        return nil, 400, "only one @context link is allowed"
                    end
                    context_url = url
                end
            end
        end
    end
    return context_url or false
end


-- H-4: removes the link values with rel "next" or "prev" (or "previous") from a response Link
-- header of the broker. They hold the internal broker path with the idPattern of the plugin.
-- `value` is a string or a list of strings; returns the same kind, or nil when nothing remains.
function _M.strip_paging_links(value)
    local values = type(value) == "table" and value or { value }
    local out = {}
    for _, h in ipairs(values) do
        if type(h) == "string" then
            local kept = {}
            for _, lv in ipairs(split_link_values(h)) do
                local paging = false
                local params = lv:match("^%s*<[^>]*>(.*)$") or ""
                for p in params:gmatch(";([^;]*)") do
                    local name, val = p:match("^%s*([%w%-]+)%s*=%s*\"?([^\"]*)\"?%s*$")
                    if name and str_lower(name) == "rel" then
                        for rel in val:gmatch("%S+") do
                            rel = str_lower(rel)
                            if rel == "next" or rel == "prev" or rel == "previous" then
                                paging = true
                            end
                        end
                    end
                end
                if not paging and lv:match("^%s*$") == nil then
                    kept[#kept + 1] = lv:match("^%s*(.-)%s*$")
                end
            end
            if #kept > 0 then
                out[#out + 1] = tab_concat(kept, ", ")
            end
        end
    end
    if #out == 0 then
        return nil
    end
    if type(value) == "table" then
        return out
    end
    return out[1]
end


function _M.link_value(url)
    return "<" .. url .. '>; rel="' .. _M.CONTEXT_REL .. '"; type="application/ld+json"'
end


-- ---------------------------------------------------------------------------------------------
-- Keys of request bodies
-- ---------------------------------------------------------------------------------------------

-- Keys must be compact terms: no ':' or '/' (prefixed names, full IRIs) and no JSON-LD keyword
-- other than the top-level @context. `@none` is allowed as a language in a languageMap.
local function check_keys(t, top, in_language_map)
    if type(t) ~= "table" then
        return true
    end
    for k, v in pairs(t) do
        if type(k) == "string" then
            if k == "@context" and top then
                -- the URLs go to OPA (context_urls)
            elseif k == "@none" and in_language_map then
                -- allowed
            elseif str_find(k, "[:/]") or str_sub(k, 1, 1) == "@" or k == "" then
                return nil, 400, "key '" .. k .. "' is not allowed (only compact terms)"
            end
            if k ~= "@context" and type(v) == "table" then
                local ok, st, r = check_keys(v, false, k == "languageMap")
                if not ok then
                    return nil, st, r
                end
            end
        elseif type(v) == "table" then
            local ok, st, r = check_keys(v, top and is_array(t), false)
            if not ok then
                return nil, st, r
            end
        end
    end
    return true
end
_M.check_keys = function(t)
    return check_keys(t, true, false)
end


-- ---------------------------------------------------------------------------------------------
-- Entities: payload forms and value validation
-- ---------------------------------------------------------------------------------------------

local NGSI_ATTR_TYPES = {
    Property = "value", GeoProperty = "value", Relationship = "object",
    LanguageProperty = "languageMap", JsonProperty = "json", ListProperty = "valueList",
    ListRelationship = "objectList", VocabProperty = "vocab",
}
_M.NGSI_ATTR_TYPES = NGSI_ATTR_TYPES

local GEOJSON_TYPES = {
    Point = true, MultiPoint = true, LineString = true, MultiLineString = true,
    Polygon = true, MultiPolygon = true, GeometryCollection = true,
}

local function is_geojson(v)
    return type(v) == "table" and not is_array(v) and GEOJSON_TYPES[v.type] == true
end

local ENTITY_MEMBERS = { id = true, type = true, ["@context"] = true, scope = true }


-- Maps one attribute instance to (NGSI type, value). `decl` is the declared NGSI type.
-- Forms: normalized ({"type":"Property","value":..}), concise ({"value":..}, {"object":..},
-- {"languageMap":..}, GeoJSON), keyValues and concise plain values (-> declared type).
function _M.normalize_attribute(raw, decl, key_values)
    if key_values or type(raw) ~= "table" or is_array(raw) then
        return decl, raw
    end
    local t = raw.type
    if type(t) == "string" and NGSI_ATTR_TYPES[t] then
        return t, raw[NGSI_ATTR_TYPES[t]], true
    end
    if raw.value ~= nil then
        if decl == "GeoProperty" and is_geojson(raw.value) then
            return "GeoProperty", raw.value, true
        end
        return "Property", raw.value, true
    end
    if raw.object ~= nil then
        return "Relationship", raw.object, true
    end
    if raw.languageMap ~= nil then
        return "LanguageProperty", raw.languageMap, true
    end
    if is_geojson(raw) then
        return "GeoProperty", raw
    end
    return decl, raw
end


-- A list of attribute instances (multi-attribute with datasetId) in normalized or concise form.
local function is_instance_list(raw)
    if not is_array(raw) or #raw == 0 then
        return false
    end
    for _, item in ipairs(raw) do
        if type(item) ~= "table" or is_array(item) then
            return false
        end
        if not (NGSI_ATTR_TYPES[item.type] or item.value ~= nil or item.object ~= nil
                or item.languageMap ~= nil) then
            return false
        end
    end
    return true
end


-- Members of an attribute fragment that carry no value (PATCH of metadata only).
local META_MEMBERS = { observedAt = true, unitCode = true, datasetId = true, instanceId = true,
                       lang = true }

local function is_metadata_only(raw)
    if type(raw) ~= "table" or is_array(raw) or next(raw) == nil then
        return false
    end
    for k in pairs(raw) do
        if not META_MEMBERS[k] then
            return false
        end
    end
    return true
end


-- G-5: value checks that the jsonschema library of APISIX does not do. The Pipeline (NiFi,
-- ValueSchemas.java) does them, so both sides accept the same values:
-- * `format` date-time, date and time, in the forms of java.time ISO_OFFSET_DATE_TIME,
--   ISO_LOCAL_DATE and ISO_OFFSET_TIME (seconds optional, fraction 1 to 9 digits, offset Z or
--   +-HH:MM[:SS] up to 18 hours, real calendar days),
-- * `[]` is only an array and `{}` is only an object (the library accepts an empty table as
--   both). Request bodies are decoded with the array metatable, so the two can be told apart.

local DAYS_IN_MONTH = { 31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31 }

local function is_date(y, m, d)
    y, m, d = tonumber(y), tonumber(m), tonumber(d)
    if m < 1 or m > 12 or d < 1 then
        return false
    end
    local max = DAYS_IN_MONTH[m]
    if m == 2 and (y % 4 == 0 and (y % 100 ~= 0 or y % 400 == 0)) then
        max = 29
    end
    return d <= max
end

-- HH:MM[:SS[.fraction]] followed by an offset.
local function is_offset_time(s)
    local h, mi, rest = s:match("^(%d%d):(%d%d)(.*)$")
    if not h or tonumber(h) > 23 or tonumber(mi) > 59 then
        return false
    end
    local sec, after_sec = rest:match("^:(%d%d)(.*)$")
    if sec then
        if tonumber(sec) > 59 then
            return false
        end
        rest = after_sec
        local frac, after_frac = rest:match("^%.(%d+)(.*)$")
        if frac then
            if #frac > 9 then
                return false
            end
            rest = after_frac
        end
    end
    if rest == "Z" or rest == "z" then
        return true
    end
    local oh, om, tail = rest:match("^[+-](%d%d):(%d%d)(.*)$")
    if not oh or tonumber(om) > 59 then
        return false
    end
    local os_ = 0
    if tail ~= "" then
        os_ = tail:match("^:(%d%d)$")
        if not os_ or tonumber(os_) > 59 then
            return false
        end
    end
    return tonumber(oh) * 3600 + tonumber(om) * 60 + tonumber(os_) <= 18 * 3600
end

local FORMATS = {
    ["date"] = function(s)
        local y, m, d = s:match("^(%d%d%d%d)%-(%d%d)%-(%d%d)$")
        return y ~= nil and is_date(y, m, d)
    end,
    ["time"] = is_offset_time,
    ["date-time"] = function(s)
        local y, m, d, t = s:match("^(%d%d%d%d)%-(%d%d)%-(%d%d)[Tt](.*)$")
        return y ~= nil and is_date(y, m, d) and is_offset_time(t)
    end,
}

-- `[]` and `{}` against the `type` keyword (a string or a list of strings).
local function table_kind_allowed(types, v)
    if type(v) ~= "table" or v == _M.null then
        return true
    end
    local want_array, want_object = false, false
    for _, t in ipairs(type(types) == "table" and types or { types }) do
        if t == "array" then
            want_array = true
        elseif t == "object" then
            want_object = true
        end
    end
    if not want_array and not want_object then
        return true     -- the library rejects a table here
    end
    if is_array(v) then
        return want_array
    end
    return want_object
end

-- Walks the value along the schema (only the keywords of contract section 3).
local function check_value_extra(schema, v, path)
    if type(schema) ~= "table" then
        return true
    end
    if schema.type ~= nil and not table_kind_allowed(schema.type, v) then
        return nil, path .. ": wrong type: expected "
            .. (type(schema.type) == "table" and tab_concat(schema.type, ", ") or schema.type)
            .. ", got " .. (is_array(v) and "array" or "object")
    end
    local fmt = FORMATS[schema.format]
    if fmt and type(v) == "string" and not fmt(v) then
        return nil, path .. ": the value is not a " .. schema.format
    end
    if type(v) ~= "table" or v == _M.null then
        return true
    end
    if is_array(v) then
        local items = schema.items
        if type(items) == "table" then
            local tuple = is_array(items)
            for i, item in ipairs(v) do
                local sub = items
                if tuple then
                    sub = items[i]
                end
                local ok, err = check_value_extra(sub, item, path .. "[" .. i .. "]")
                if not ok then
                    return nil, err
                end
            end
        end
        return true
    end
    local props = type(schema.properties) == "table" and schema.properties or nil
    local extra = type(schema.additionalProperties) == "table" and schema.additionalProperties
        or nil
    for k, item in pairs(v) do
        local sub = extra
        if props and props[k] ~= nil then
            sub = props[k]
        end
        if sub then
            local ok, err = check_value_extra(sub, item, path .. "." .. tostring(k))
            if not ok then
                return nil, err
            end
        end
    end
    return true
end


-- The schema for the library: without `format`. The library checks date and date-time with its
-- own, stricter regular expressions (seconds required) and some other formats (email, uri, ...)
-- that the Pipeline treats as annotations only. Without them, both sides agree (G-5). One copy
-- per schema table, so the validator cache of core.schema keeps working.
local library_schemas = setmetatable({}, { __mode = "k" })

local function without_formats(schema)
    if type(schema) ~= "table" then
        return schema
    end
    local out = setmetatable({}, getmetatable(schema))
    for k, v in pairs(schema) do
        if not (k == "format" and type(v) == "string") then
            out[k] = without_formats(v)
        end
    end
    return out
end


-- Validates one value: the checks above, then `validator` (core.schema.check).
function _M.check_value(schema, value, validator)
    local ok, err = check_value_extra(schema, value, "value")
    if not ok then
        return nil, err
    end
    local lib_schema = library_schemas[schema]
    if not lib_schema then
        lib_schema = without_formats(schema)
        library_schemas[schema] = lib_schema
    end
    return validator(lib_schema, value)
end


-- R-22 (R-39, AC-6): the members of an attribute in normalized or concise form besides its type
-- and its value. A writer can set only this metadata; a sub-attribute or a system member is not
-- part of the Data structure (closed world). The Pipeline sink (EntityMapper) has the same rule;
-- both read t/attribute-cases.json. `instanceId` only in a partial write (an instance of a
-- multi-attribute).
local ATTRIBUTE_METADATA = { observedAt = true, unitCode = true, datasetId = true, lang = true }

local function check_members(name, raw, value_key, partial)
    for k, v in pairs(raw) do
        if k ~= "type" and k ~= value_key and not ATTRIBUTE_METADATA[k]
                and not (partial and k == "instanceId") then
            return nil, 400, "attribute " .. name .. " has the member " .. tostring(k)
                .. ", which the Data structure does not define"
        end
        if k == "observedAt" then
            if type(v) ~= "string" or not FORMATS["date-time"](v) then
                return nil, 400, "the observedAt of attribute " .. name .. " is not a date-time"
            end
        elseif k ~= value_key and k ~= "type" and type(v) ~= "string" then
            return nil, 400, "the member " .. tostring(k) .. " of attribute " .. name
                .. " must be a string"
        end
    end
    return true
end


local function validate_instance(name, raw, decls, key_values, partial, validator)
    if raw == _M.null then
        return nil, 400, "attribute " .. name .. " has no value"
    end
    if partial and not key_values and is_metadata_only(raw) then
        return check_members(name, raw, nil, true)
    end
    local last_reason
    for _, d in ipairs(decls) do
        local ngsi, value, structured = _M.normalize_attribute(raw, d.ngsi, key_values)
        if structured then
            local ok, st, r = check_members(name, raw, NGSI_ATTR_TYPES[ngsi], partial)
            if not ok then
                return nil, st, r
            end
        end
        if ngsi ~= d.ngsi then
            last_reason = "attribute " .. name .. " must be a " .. d.ngsi
        elseif value == nil then
            if partial and structured ~= nil then
                return true
            end
            -- normalized form without its value member
            if partial and type(raw) == "table" and raw.type == ngsi then
                return true
            end
            last_reason = "attribute " .. name .. " has no value"
        elseif d.schema and validator then
            local ok, err = _M.check_value(d.schema, value, validator)
            if ok then
                return true
            end
            last_reason = "attribute " .. name .. " has an invalid value: " .. tostring(err)
        else
            return true
        end
    end
    return nil, 400, last_reason or ("attribute " .. name .. " is not valid")
end


-- Validates one attribute (any form). `decls` are the declarations that can apply.
function _M.validate_attribute(name, raw, decls, opts)
    if not decls or #decls == 0 then
        return nil, 400, "attribute " .. name .. " is not defined for this dataset"
    end
    if raw == nil or raw == _M.null then
        return nil, 400, "attribute " .. name .. " has no value"
    end
    if not opts.key_values and is_instance_list(raw) then
        for _, inst in ipairs(raw) do
            local ok, st, r = validate_instance(name, inst, decls, false, opts.partial,
                                                opts.validator)
            if not ok then
                return nil, st, r
            end
        end
        return true
    end
    return validate_instance(name, raw, decls, opts.key_values, opts.partial, opts.validator)
end


local function entity_types_of(e)
    if type(e.type) == "string" then
        return { e.type }
    end
    if type(e.type) == "table" and is_array(e.type) then
        return e.type
    end
    return nil
end


-- Declarations of an attribute name for the given entity types (or for all types of the
-- dataset when the request does not name a type, as in a PATCH).
function _M.decls_for(idx, name, type_names)
    local all = idx.attrs[name]
    if not all then
        return nil
    end
    if not type_names then
        return all
    end
    local out = {}
    for _, d in ipairs(all) do
        for _, tn in ipairs(type_names) do
            if d.type_name == tn then
                out[#out + 1] = d
            end
        end
    end
    return out
end


-- Checks the form and the values of an entity body and returns its facts for OPA (C11):
--   { id, ref_id, types, attributes, contexts }
-- OPA decides the Dataset in the ID, the entity types, the type part of the ID, the attributes
-- and the @context (D10). An attribute whose declaration is not known here is not validated:
-- OPA rejects it. opts:
--   mode       "create" (id, type and required attributes needed), "replace" (type and required
--              attributes needed, id optional), "partial" (fragment, nothing required)
--   path_id    the ID from the path; a body id must be equal
--   key_values keyValues/simplified form
--   validator  function(schema, value) -> ok, err
function _M.validate_entity(e, idx, opts)
    if type(e) ~= "table" or is_array(e) then
        return nil, 400, "an entity must be a JSON object"
    end
    local ok, st, r = _M.check_keys(e)
    if not ok then
        return nil, st, r
    end
    local contexts = new_array()
    if e["@context"] ~= nil then
        contexts, st, r = _M.context_urls(e["@context"])
        if not contexts then
            return nil, st, r
        end
    end
    if e.id ~= nil and type(e.id) ~= "string" then
        return nil, 400, "the entity ID must be a string"
    end
    if e.id == nil and opts.mode == "create" then
        return nil, 400, "the entity ID is missing"
    end
    if opts.path_id and e.id ~= nil and e.id ~= opts.path_id then
        return nil, 400, "the entity ID in the body differs from the ID in the path"
    end
    local type_names
    if e.type ~= nil then
        type_names = entity_types_of(e)
        if not type_names or #type_names == 0 then
            return nil, 400, "the entity type must be a string or a list of strings"
        end
        for _, tn in ipairs(type_names) do
            if type(tn) ~= "string" then
                return nil, 400, "the entity type must be a string or a list of strings"
            end
        end
    elseif opts.mode ~= "partial" then
        return nil, 400, "the entity type is missing"
    end
    -- H-6: a fragment without type (PATCH /entities/{id}/attrs) is checked against the type in
    -- the ID, not against all types of the dataset.
    local ref_id = e.id or opts.path_id
    local value_types = type_names
    if not value_types and ref_id ~= nil then
        value_types = { _M.id_type(ref_id) }
    end
    if e.scope ~= nil and type(e.scope) ~= "string" and not is_array(e.scope) then
        return nil, 400, "scope must be a string or a list of strings"
    end
    local attributes = new_array()
    for name, raw in pairs(e) do
        if not ENTITY_MEMBERS[name] then
            attributes[#attributes + 1] = name
            local decls = _M.decls_for(idx, name, value_types)
            if decls and #decls > 0 then
                ok, st, r = _M.validate_attribute(name, raw, decls, {
                    key_values = opts.key_values,
                    partial = opts.mode == "partial",
                    validator = opts.validator,
                })
                if not ok then
                    return nil, st, r
                end
            end
        end
    end
    tab_sort(attributes)
    if opts.mode ~= "partial" and type_names then
        for _, tn in ipairs(type_names) do
            local t = idx.types[tn]
            for _, req in ipairs(t and t.required or {}) do
                if e[req] == nil then
                    return nil, 400, "required attribute " .. req .. " is missing"
                end
            end
        end
    end
    local types
    if type_names then
        types = new_array()
        for i, tn in ipairs(type_names) do
            types[i] = tn
        end
    end
    return { id = e.id, ref_id = ref_id, types = types, attributes = attributes,
             contexts = contexts }
end


-- The entity type part of any entity ID of the form urn:ngsi-ld:<dataset>:<entityType>:<localId>
-- (C1), without a check of the Dataset (OPA checks it). Used to find the declarations of the
-- attributes, which validate the values.
function _M.id_type(id)
    if type(id) ~= "string" then
        return nil
    end
    return id:match("^urn:ngsi%-ld:[^:]+:([^:]+):.")
end


-- The entity type in an entity ID of the form urn:ngsi-ld:<ds>:<entityType>:<localId> (C1).
function _M.type_from_id(id, ds)
    if not _M.has_dataset_prefix(id, ds) then
        return nil
    end
    return str_sub(id, #_M.dataset_prefix(ds) + 1):match("^([^:]+):.")
end


-- E4 (AC-43): a write without @context and without a Link header gets the context of its
-- entity type (internal form). The type comes from the body, else from the entity ID
-- (`id`, or the ID in the path). An attribute fragment (`fragment`) has no entity type, so the
-- type comes from the ID only. Sets obj["@context"]; returns true when it set it, false when
-- the body has its own @context, or nil, 400, reason for an unknown type.
function _M.add_default_context(obj, idx, id, fragment)
    if type(obj) ~= "table" or is_array(obj) or obj["@context"] ~= nil then
        return false
    end
    local names = not fragment and entity_types_of(obj) or nil
    if not names then
        local tn = _M.type_from_id(id or obj.id, idx.ds)
        if not tn then
            return nil, 400, "the entity type is missing; send @context or a Link header"
        end
        names = { tn }
    end
    local list, seen = new_array(), {}
    for _, tn in ipairs(names) do
        local t = type(tn) == "string" and idx.types[tn]
        if not t then
            return nil, 400, "entity type " .. tostring(tn) .. " is not a type of this dataset"
        end
        local url = _M.to_internal(idx, t.context_url)
        if not seen[url] then
            seen[url] = true
            list[#list + 1] = url
        end
    end
    obj["@context"] = #list == 1 and list[1] or list
    return true
end


-- Writes and deletes on /entities/{id}/attrs[/{attr}] without a context: the Link header with
-- the context (internal form) of the entity type in the ID (contract C1). The broker then
-- expands the attribute names with the vocabulary of the type, also for a DELETE without body.
-- Returns the Link header value, or nil, 400, reason for an ID without a type of the dataset.
function _M.default_context_link(idx, id)
    local tn = _M.type_from_id(id, idx.ds)
    if not tn then
        return nil, 400, "the entity type is missing; send @context or a Link header"
    end
    local t = idx.types[tn]
    if not t then
        return nil, 400, "entity type " .. tn .. " is not a type of this dataset"
    end
    return _M.link_value(_M.to_internal(idx, t.context_url))
end


-- Checks the body of PATCH/PUT /entities/{id}/attrs/{attr}: one attribute fragment, and returns
-- its facts (as validate_entity). `opts.id` is the entity ID of the path. The attribute is
-- validated against the type in the ID, also when the request has a Link header or an @context
-- (H-6); OPA decides that the type and the attribute belong to the Dataset.
function _M.validate_attribute_fragment(name, body, idx, opts)
    if type(body) ~= "table" or is_array(body) then
        return nil, 400, "an attribute fragment must be a JSON object"
    end
    local ok, st, r = _M.check_keys(body)
    if not ok then
        return nil, st, r
    end
    local contexts = new_array()
    if body["@context"] ~= nil then
        contexts, st, r = _M.context_urls(body["@context"])
        if not contexts then
            return nil, st, r
        end
    end
    local copy = {}
    for k, v in pairs(body) do
        if k ~= "@context" then
            copy[k] = v
        end
    end
    local decls = _M.decls_for(idx, name, { _M.id_type(opts.id) })
    if decls and #decls > 0 then
        ok, st, r = _M.validate_attribute(name, copy, decls, opts)
        if not ok then
            return nil, st, r
        end
    end
    local attributes = new_array()
    attributes[1] = name
    return { ref_id = opts.id, attributes = attributes, contexts = contexts }
end


-- ---------------------------------------------------------------------------------------------
-- Batch operations
-- ---------------------------------------------------------------------------------------------

local function error_entry(id, reason)
    return {
        entityId = type(id) == "string" and id or "",
        error = _M.problem(400, "BadRequestData", "Invalid entity", reason),
    }
end
_M.batch_error_entry = error_entry


-- Checks the form of every item of a batch. Returns `prepared`: { entries, errors }. `entries`
-- has one { item, id, fact } for each item that passed the form checks (`fact` goes to OPA,
-- C11); `errors` has the error entries of the other items.
function _M.batch_facts(op, list, idx, opts)
    local entries, errors = {}, {}
    local mode = "create"
    if op == "update" or op == "merge" or (op == "upsert" and opts.update_only) then
        mode = "partial"
    end
    for _, item in ipairs(list) do
        if op == "delete" then
            if type(item) == "string" then
                entries[#entries + 1] = { item = item, id = item, fact = {
                    id = item, attributes = new_array(), contexts = new_array() } }
            else
                errors[#errors + 1] = error_entry(nil, "a batch delete needs a list of entity IDs")
            end
        else
            local id = type(item) == "table" and not is_array(item) and item.id or nil
            local fact, _, reason = _M.validate_entity(item, idx, {
                mode = mode, key_values = opts.key_values, validator = opts.validator,
            })
            if fact and mode == "partial" and fact.id == nil then
                fact, reason = nil, "the entity ID is missing"
            end
            if fact then
                entries[#entries + 1] = { item = item, id = id, fact = fact }
            else
                errors[#errors + 1] = error_entry(id, reason)
            end
        end
    end
    return { entries = entries, errors = errors }
end


-- The facts of the entries of `prepared` for OPA, in their order.
function _M.batch_entity_facts(prepared)
    local out = new_array()
    for i, en in ipairs(prepared.entries) do
        out[i] = en.fact
    end
    return out
end


-- Applies the OPA decision to a prepared batch. `denied` maps the index of an entry (from 0, as
-- in the OPA input) to the reason. Returns valid (the items for the broker), valid_ids, errors,
-- and true when a context was added (opts.add_context, E4).
function _M.batch_apply(prepared, denied, idx, opts)
    local valid, valid_ids, errors, added = new_array(), {}, {}, false
    for _, e in ipairs(prepared.errors) do
        errors[#errors + 1] = e
    end
    for i, en in ipairs(prepared.entries) do
        local reason = type(denied) == "table" and denied[tostring(i - 1)] or nil
        if reason then
            errors[#errors + 1] = error_entry(en.id, reason)
        else
            local ok = true
            if opts.add_context and type(en.item) == "table" then
                local set, _, r = _M.add_default_context(en.item, idx)
                if set == nil then
                    ok = false
                    errors[#errors + 1] = error_entry(en.id, r)
                elseif set then
                    added = true
                end
            end
            if ok then
                valid[#valid + 1] = en.item
                valid_ids[#valid_ids + 1] = en.id
            end
        end
    end
    return valid, valid_ids, errors, added
end


-- Merges the plugin errors with the broker result into one BatchOperationResult.
-- Returns nil when there are no plugin errors (the broker response goes to the client as is).
function _M.merge_batch_result(forwarded_ids, status, body, plugin_errors)
    if #plugin_errors == 0 then
        return nil
    end
    local success, errors = new_array(), new_array()
    if #forwarded_ids > 0 then
        if status == 207 and type(body) == "table" and not is_array(body) then
            for _, id in ipairs(body.success or {}) do
                success[#success + 1] = id
            end
            for _, e in ipairs(body.errors or {}) do
                errors[#errors + 1] = e
            end
        elseif status and status >= 200 and status < 300 then
            for _, id in ipairs(forwarded_ids) do
                success[#success + 1] = id
            end
        else
            local err = type(body) == "table" and not is_array(body) and body
                or _M.problem(status or 502, "InternalError", "Broker error",
                              "the broker did not process the request")
            for _, id in ipairs(forwarded_ids) do
                errors[#errors + 1] = { entityId = id, error = err }
            end
        end
    end
    for _, e in ipairs(plugin_errors) do
        errors[#errors + 1] = e
    end
    return 207, { success = success, errors = errors }
end


-- ---------------------------------------------------------------------------------------------
-- Entity selectors (POST /entityOperations/query, subscriptions)
-- ---------------------------------------------------------------------------------------------

local SELECTOR_KEYS = { id = true, idPattern = true, type = true }

-- Checks the form of entity selectors and returns their facts: { ids, id_patterns, parsed }.
-- `parsed[i]` is the parsed idPattern of selector i. OPA decides the Dataset (AC-10, AC-11).
function _M.selector_facts(list)
    if type(list) ~= "table" or not is_array(list) or #list == 0 then
        return nil, 400, "entities must be a non-empty list"
    end
    local facts = { ids = new_array(), id_patterns = new_array(), parsed = {} }
    for i, sel in ipairs(list) do
        if type(sel) ~= "table" or is_array(sel) then
            return nil, 400, "an entity selector must be a JSON object"
        end
        for k in pairs(sel) do
            if not SELECTOR_KEYS[k] then
                return nil, 400, "entity selector member " .. tostring(k) .. " is not allowed"
            end
        end
        if sel.id ~= nil then
            if type(sel.id) ~= "string" then
                return nil, 400, "the id of an entity selector must be a string"
            end
            facts.ids[#facts.ids + 1] = sel.id
        end
        if sel.idPattern ~= nil then
            local parsed, st, r = _M.parse_id_pattern(sel.idPattern)
            if not parsed then
                return nil, st, r
            end
            facts.parsed[i] = parsed
            facts.id_patterns[#facts.id_patterns + 1] = parsed.literal
        end
    end
    return facts
end


-- After OPA allowed the selectors: every idPattern is wrapped; a selector without id and
-- idPattern gets the default pattern of the Dataset. Changes the list in place.
function _M.apply_selectors(list, ds, facts)
    for i, sel in ipairs(list) do
        local parsed = facts and facts.parsed[i]
        if parsed then
            local wrapped = _M.wrap_id_pattern(parsed, ds)
            if not wrapped then
                return nil, 400, "idPattern must start with ^" .. _M.dataset_prefix(ds)
            end
            sel.idPattern = wrapped
        elseif sel.id == nil then
            sel.idPattern = _M.default_id_pattern(ds)
        end
    end
    return list
end


-- One selector per type of the dataset, limited to the dataset.
function _M.selectors_for_types(idx)
    local out = new_array()
    for _, tn in ipairs(idx.type_names) do
        out[#out + 1] = { type = tn, idPattern = _M.default_id_pattern(idx.ds) }
    end
    return out
end


-- POST /entityOperations/query body.
local QUERY_KEYS = {
    type = true, entities = true, attrs = true, pick = true, omit = true, q = true, geoQ = true,
    csf = true, temporalQ = true, scopeQ = true, lang = true, ["@context"] = true,
}

-- Checks the form of a query body and returns its facts: { contexts, ids, id_patterns, parsed }.
function _M.query_body_facts(body)
    if type(body) ~= "table" or is_array(body) then
        return nil, 400, "the query must be a JSON object"
    end
    local ok, st, r = _M.check_keys(body)
    if not ok then
        return nil, st, r
    end
    for k in pairs(body) do
        if not QUERY_KEYS[k] then
            return nil, 400, "query member " .. tostring(k) .. " is not allowed"
        end
    end
    local contexts = new_array()
    if body["@context"] ~= nil then
        contexts, st, r = _M.context_urls(body["@context"])
        if not contexts then
            return nil, st, r
        end
    end
    if body.type ~= nil and body.type ~= "Query" then
        return nil, 400, "the query type must be Query"
    end
    local facts = { ids = new_array(), id_patterns = new_array(), parsed = {} }
    if body.entities ~= nil then
        facts, st, r = _M.selector_facts(body.entities)
        if not facts then
            return nil, st, r
        end
    end
    facts.contexts = contexts
    return facts
end


-- After OPA allowed the query: the selectors are limited to the Dataset; without selectors the
-- query gets one selector per type of the Dataset.
function _M.apply_query_body(body, idx, facts)
    if body.entities ~= nil then
        local ok, st, r = _M.apply_selectors(body.entities, idx.ds, facts)
        if not ok then
            return nil, st, r
        end
    else
        body.entities = _M.selectors_for_types(idx)
    end
    return body
end


-- ---------------------------------------------------------------------------------------------
-- Response size (fail closed)
-- ---------------------------------------------------------------------------------------------

-- Reads a response body of at most `max` bytes. `content_length` is the header value (may be
-- nil), `reader(size)` returns the next chunk, nil at the end, or nil and an error. Returns the
-- body, or nil, reason and true when the body is larger than `max`.
function _M.read_limited(content_length, reader, max)
    local len = tonumber(content_length)
    if len and len > max then
        return nil, "the response is larger than " .. max .. " bytes", true
    end
    if not reader then
        return ""
    end
    local chunks, size = {}, 0
    while true do
        local chunk, err = reader(65536)
        if err then
            return nil, err
        end
        if not chunk then
            break
        end
        size = size + #chunk
        if size > max then
            return nil, "the response is larger than " .. max .. " bytes", true
        end
        chunks[#chunks + 1] = chunk
    end
    return tab_concat(chunks)
end


-- ---------------------------------------------------------------------------------------------
-- Response filters (join)
-- ---------------------------------------------------------------------------------------------

-- H-1: the filter fails closed. It treats an entity as one of the own Dataset only when OPA
-- allowed its `id` (or the object reference). `own(id)` is the predicate of the OPA decision
-- (allowed_ids, D10): the plugin first collects the IDs of the response (response_ids), asks OPA,
-- then filters with the answer. Everything embedded below a Relationship that
-- does not have such an `id` (also an object without any `id`, as Scorpio sends it for
-- `pick`/`omit`) is replaced by the object reference; without a usable reference the attribute
-- is removed.

local REMOVE = {}       -- marker: remove the attribute or the list item
local EMPTY = {}

local function is_object(t)
    return type(t) == "table" and not is_array(t)
end

-- An embedded entity in the keyValues form: a JSON object with an IRI-like id and a type that is
-- not an attribute type (for attributes without a Relationship declaration).
local function is_entity(t)
    return is_object(t) and type(t.id) == "string"
        and str_find(t.id, ":", 1, true) ~= nil and t.type ~= nil
        and not (type(t.type) == "string" and NGSI_ATTR_TYPES[t.type])
end

local function is_own(t, own)
    return is_object(t) and type(t.id) == "string" and own(t.id) == true
end

-- An object reference: a string, or a non-empty list of strings.
local function is_ref(v)
    if type(v) == "string" then
        return true
    end
    if not is_array(v) or #v == 0 then
        return false
    end
    for _, item in ipairs(v) do
        if type(item) ~= "string" then
            return false
        end
    end
    return true
end

local function is_own_ref(v, own)
    if not is_ref(v) then
        return false
    end
    for _, item in ipairs(type(v) == "string" and { v } or v) do
        if own(item) ~= true then
            return false
        end
    end
    return true
end

-- Members that hold user data and are not searched for embedded entities.
local DATA_MEMBERS = { value = true, json = true, languageMap = true, valueList = true,
                       vocab = true }

-- Scalar metadata that a rebuilt Relationship keeps.
local REL_META = { observedAt = true, datasetId = true, instanceId = true, createdAt = true,
                   modifiedAt = true, deletedAt = true }

-- An attribute in normalized or concise form (not a keyValues value).
local function is_attr_struct(v)
    if not is_object(v) then
        return false
    end
    if type(v.type) == "string" and NGSI_ATTR_TYPES[v.type] then
        return true
    end
    for k in pairs(NGSI_ATTR_TYPES) do
        if v[NGSI_ATTR_TYPES[k]] ~= nil then
            return true
        end
    end
    return v.entity ~= nil or v.entityList ~= nil
end

local function is_rel_struct(v)
    if not is_object(v) then
        return false
    end
    if type(v.type) == "string" and NGSI_ATTR_TYPES[v.type] then
        return v.type == "Relationship" or v.type == "ListRelationship"
    end
    return v.object ~= nil or v.objectList ~= nil or v.entity ~= nil or v.entityList ~= nil
end

-- Names of the Relationship attributes of an entity: from its types, or of all types of the
-- Dataset when a type is missing or unknown.
local function rel_names_of(e, rels)
    if not rels then
        return EMPTY
    end
    local names = entity_types_of(e)
    if not names or #names == 0 then
        return rels.any
    end
    local out = {}
    for _, tn in ipairs(names) do
        if type(tn) ~= "string" or not rels.known[tn] then
            return rels.any
        end
        for n in pairs(rels.by_type[tn] or EMPTY) do
            out[n] = true
        end
    end
    return out
end

local function copy_meta(from, to)
    for k, m in pairs(from) do
        if REL_META[k] and type(m) ~= "table" then
            to[k] = m
        end
    end
    return to
end

local filter_inline_entity, filter_attr

-- Searches the members of an attribute (sub-attributes) that are not data members.
local function filter_members(v, own, rels, skip)
    local changed = false
    for k, sub in pairs(v) do
        if type(sub) == "table" and not DATA_MEMBERS[k] and not (skip and skip[k]) then
            local nv, c = filter_attr(sub, own, rels, false)
            if c then
                changed = true
                if nv == REMOVE then
                    v[k] = nil
                else
                    v[k] = nv
                end
            end
        end
    end
    return changed
end

local REL_MEMBERS = { object = true, entity = true }
local LIST_MEMBERS = { objectList = true, entityList = true }

-- objectList item: a string or {"object": <string>}.
local function list_ref(item)
    if type(item) == "string" then
        return item
    end
    if is_object(item) and type(item.object) == "string" then
        for _, m in pairs(item) do
            if type(m) == "table" then
                return nil
            end
        end
        return item.object
    end
    return nil
end

local function filter_list_relationship(v, own, rels)
    local clean = v.objectList ~= nil or v.entityList ~= nil
    if v.objectList ~= nil then
        if not is_array(v.objectList) then
            clean = false
        else
            for _, item in ipairs(v.objectList) do
                local ref = list_ref(item)
                if not ref or own(ref) ~= true then
                    clean = false
                end
            end
        end
    end
    if v.entityList ~= nil then
        if not is_array(v.entityList) then
            clean = false
        else
            for _, item in ipairs(v.entityList) do
                if not is_own(item, own) then
                    clean = false
                end
            end
        end
    end
    if clean then
        local changed = false
        for _, item in ipairs(v.entityList or EMPTY) do
            if filter_inline_entity(item, own, rels) then
                changed = true
            end
        end
        if filter_members(v, own, rels, LIST_MEMBERS) then
            changed = true
        end
        return v, changed
    end
    -- Rebuild: references, own embedded entities and scalar metadata only.
    local refs, kept = new_array(), new_array()
    if is_array(v.objectList) then
        for _, item in ipairs(v.objectList) do
            local ref = list_ref(item)
            if ref then
                refs[#refs + 1] = type(item) == "string" and item or { object = ref }
            end
        end
    end
    if is_array(v.entityList) then
        for _, item in ipairs(v.entityList) do
            if is_own(item, own) then
                filter_inline_entity(item, own, rels)
                kept[#kept + 1] = item
            end
        end
    end
    if #refs == 0 and #kept == 0 then
        return REMOVE, true
    end
    local out = copy_meta(v, { type = "ListRelationship", objectList = refs })
    if #kept > 0 then
        out.entityList = kept
    end
    return out, true
end

local function filter_relationship(v, own, rels)
    if v.type == "ListRelationship" or v.objectList ~= nil or v.entityList ~= nil then
        return filter_list_relationship(v, own, rels)
    end
    local obj, ent = v.object, v.entity
    local clean = obj ~= nil or ent ~= nil
    if obj ~= nil and not is_own_ref(obj, own) and not is_own(obj, own) then
        clean = false
    end
    if ent ~= nil then
        if is_array(ent) then
            for _, item in ipairs(ent) do
                if not is_own(item, own) then
                    clean = false
                end
            end
        elseif not is_own(ent, own) then
            clean = false
        end
    end
    if clean then
        local changed, embedded = false, {}
        if is_array(ent) then
            for _, item in ipairs(ent) do
                embedded[#embedded + 1] = item
            end
        elseif is_object(ent) then
            embedded[#embedded + 1] = ent
        end
        if is_object(obj) then
            embedded[#embedded + 1] = obj
        end
        for _, item in ipairs(embedded) do
            if filter_inline_entity(item, own, rels) then
                changed = true
            end
        end
        if filter_members(v, own, rels, REL_MEMBERS) then
            changed = true
        end
        return v, changed
    end
    -- Rebuild: {"type":"Relationship","object":<reference>} with scalar metadata.
    local ref
    if is_ref(obj) then
        ref = obj
    elseif is_object(obj) and type(obj.id) == "string" then
        ref = obj.id
    elseif is_object(ent) and type(ent.id) == "string" then
        ref = ent.id
    end
    if not ref then
        return REMOVE, true
    end
    return copy_meta(v, { type = "Relationship", object = ref }), true
end

-- Returns the new value (or REMOVE) and whether it changed. `rel_name`: the attribute is
-- declared as a Relationship, so a JSON object as its keyValues value is an embedded entity.
filter_attr = function(v, own, rels, rel_name)
    if type(v) ~= "table" then
        return v, false
    end
    if is_array(v) then
        local out, changed = new_array(), false
        for _, item in ipairs(v) do
            local nv, c = filter_attr(item, own, rels, rel_name)
            if c then
                changed = true
            end
            if nv ~= REMOVE then
                out[#out + 1] = nv
            end
        end
        if not changed then
            return v, false
        end
        if #out == 0 then
            return REMOVE, true
        end
        return out, true
    end
    if is_rel_struct(v) then
        return filter_relationship(v, own, rels)
    end
    if is_entity(v) or (rel_name and not is_attr_struct(v)) then
        -- keyValues form: the Relationship value is the embedded entity
        if is_own(v, own) then
            return v, filter_inline_entity(v, own, rels)
        end
        if type(v.id) == "string" then
            return v.id, true
        end
        return REMOVE, true
    end
    return v, filter_members(v, own, rels, nil)
end


filter_inline_entity = function(e, own, rels)
    if not is_object(e) then
        return false
    end
    local names = rel_names_of(e, rels)
    local changed = false
    for k, v in pairs(e) do
        if not ENTITY_MEMBERS[k] and type(v) == "table" then
            local nv, c = filter_attr(v, own, rels, names[k] == true)
            if c then
                changed = true
                if nv == REMOVE then
                    e[k] = nil
                else
                    e[k] = nv
                end
            end
        end
    end
    return changed
end


-- A top-level element stays when OPA allowed its `id`. Without join an element without
-- `id` stays too (the query is scoped to the Dataset, and `pick` can drop the `id`); with join
-- (`joined`) it is removed (H-1).
local function keep_top(e, own, joined)
    if type(e) == "table" and type(e.id) == "string" then
        return own(e.id) == true
    end
    return not joined
end


-- Filters an entity response (one entity or a list, also GeoJSON):
-- * top-level elements of another dataset are removed (join=flat; also a safety net),
-- * with inline=true, everything embedded below a Relationship without an allowed id is
--   replaced by the object reference.
-- `own(id)`: the OPA decision for an ID. `joined`: the request had join or joinLevel. `rels`:
-- idx.rels (Relationship names).
-- Returns the new body and whether it changed, or nil, true, reason when a single entity of
-- the answer cannot be checked.
function _M.filter_entities(body, own, inline, joined, rels)
    if type(body) ~= "table" then
        return body, false
    end
    local changed = false
    -- GeoJSON (Accept: application/geo+json, F-15): a FeatureCollection or one Feature. The
    -- entity attributes are in `properties`.
    if not is_array(body) and body.type == "FeatureCollection" then
        if not is_array(body.features) and body.features ~= nil
                and not (is_object(body.features) and next(body.features) == nil) then
            return nil, true, "the GeoJSON features cannot be checked"
        end
        local kept = new_array()
        for _, f in ipairs(body.features or EMPTY) do
            if not keep_top(f, own, joined) then
                changed = true
            else
                if inline and type(f) == "table" and filter_inline_entity(f.properties, own, rels)
                then
                    changed = true
                end
                kept[#kept + 1] = f
            end
        end
        body.features = kept
        return body, changed
    end
    if not is_array(body) and body.type == "Feature" then
        if not keep_top(body, own, joined) then
            return nil, true, "the GeoJSON feature is not an entity of this dataset"
        end
        if inline then
            changed = filter_inline_entity(body.properties, own, rels)
        end
        return body, changed
    end
    if is_array(body) then
        local kept = new_array()
        for _, e in ipairs(body) do
            if not keep_top(e, own, joined) then
                changed = true
            else
                if inline and filter_inline_entity(e, own, rels) then
                    changed = true
                end
                kept[#kept + 1] = e
            end
        end
        return kept, changed
    end
    if not keep_top(body, own, joined) then
        return nil, true, "the entity is not an entity of this dataset"
    end
    if inline then
        changed = filter_inline_entity(body, own, rels)
    end
    return body, changed
end


-- The entity IDs of an entity response that the filter checks, for the OPA decision (C11). It
-- runs the filter on its own copy with a predicate that records every ID and allows it, so the
-- list has every ID the real filter asks for. Returns the list, or nil and the reason when the
-- body cannot be checked (as filter_response).
function _M.response_ids(status, content_type, body, opts, codec)
    local ids = new_array()
    if status >= 300 or body == nil or body == "" then
        return ids
    end
    if type(content_type) ~= "string" or not str_find(str_lower(content_type), "json", 1, true)
    then
        return nil, "the broker response is not JSON"
    end
    local data = codec.decode(body)
    if data == nil then
        return nil, "the broker response cannot be decoded"
    end
    local seen = {}
    local function record(id)
        if type(id) == "string" and not seen[id] then
            seen[id] = true
            ids[#ids + 1] = id
        end
        return true
    end
    local _, _, reason = _M.filter_entities(data, record, opts.inline, opts.joined, opts.rels)
    if reason then
        return nil, reason
    end
    return ids
end


-- The predicate of an OPA decision: true for the IDs in `allowed_ids`.
function _M.own_predicate(allowed_ids)
    local set = {}
    for _, id in ipairs(type(allowed_ids) == "table" and allowed_ids or {}) do
        set[id] = true
    end
    return function(id)
        return set[id] == true
    end
end


-- G-2: checks and filters a broker response that crosses the Dataset boundary (entities with
-- join or as GeoJSON, a subscription). Fail closed: when the body is not JSON, cannot be
-- decoded or cannot be encoded again, the result is nil and the reason; the plugin then sends
-- 502 and never the body. `kind` is "entities" or "subscription"; `codec` has decode and
-- encode (the cjson instance of the plugin). Error answers (status >= 300) and empty bodies
-- carry no entities and stay as they are. Returns the body to send.
function _M.filter_response(kind, status, content_type, body, opts, codec)
    if status >= 300 or body == nil or body == "" then
        return body or ""
    end
    if type(content_type) ~= "string" or not str_find(str_lower(content_type), "json", 1, true)
    then
        return nil, "the broker response is not JSON"
    end
    local data = codec.decode(body)
    if data == nil then
        return nil, "the broker response cannot be decoded"
    end
    local changed
    if kind == "entities" then
        local reason
        data, changed, reason = _M.filter_entities(data, opts.own, opts.inline,
            opts.joined, opts.rels)
        if data == nil then
            return nil, reason
        end
    elseif kind == "subscription" then
        changed = _M.strip_marker(data)
    else
        return nil, "unknown response filter"
    end
    if not changed then
        return body
    end
    local out = codec.encode(data)
    if out == nil then
        return nil, "the filtered response cannot be encoded"
    end
    return out
end


-- ---------------------------------------------------------------------------------------------
-- /types and /attributes (GS CIM 009 V1.9.1, 5.7.5 - 5.7.10)
-- ---------------------------------------------------------------------------------------------

local function sorted_keys(t)
    local out = new_array()
    for k in pairs(t) do
        out[#out + 1] = k
    end
    tab_sort(out)
    return out
end


-- Types with at least one entity of the dataset, in configuration order.
local function types_with_entities(idx, counts)
    local out = {}
    for _, tn in ipairs(idx.type_names) do
        if (counts[tn] or 0) > 0 then
            out[#out + 1] = tn
        end
    end
    return out
end
_M.types_with_entities = types_with_entities


-- counts: type name -> entity count of the dataset.
function _M.entity_type_list(idx, counts)
    local list = new_array()
    for _, tn in ipairs(types_with_entities(idx, counts)) do
        list[#list + 1] = tn
    end
    return {
        id = "urn:ngsi-ld:EntityTypeList:" .. idx.ds,
        type = "EntityTypeList",
        typeList = list,
    }
end


-- details=true. The id is the type name (the plugin does not expand terms). entityCount is an
-- addition to the standard shape (AC-39).
function _M.entity_types_details(idx, counts)
    local out = new_array()
    for _, tn in ipairs(types_with_entities(idx, counts)) do
        out[#out + 1] = {
            id = tn,
            type = "EntityType",
            typeName = tn,
            attributeNames = sorted_keys(idx.types[tn].attributes),
            entityCount = counts[tn],
        }
    end
    return out
end


function _M.entity_type_info(idx, counts, tn)
    local t = idx.types[tn]
    if not t or (counts[tn] or 0) == 0 then
        return nil
    end
    local details = new_array()
    for _, name in ipairs(sorted_keys(t.attributes)) do
        local types = new_array()
        types[1] = t.attributes[name]
        details[#details + 1] = {
            id = name, type = "Attribute", attributeName = name, attributeTypes = types,
        }
    end
    return {
        id = tn, type = "EntityTypeInfo", typeName = tn, entityCount = counts[tn],
        attributeDetails = details,
    }
end


-- Attributes of the types with entities.
local function attribute_names(idx, counts)
    local names = {}
    for _, tn in ipairs(types_with_entities(idx, counts)) do
        for name in pairs(idx.types[tn].attributes) do
            names[name] = true
        end
    end
    return sorted_keys(names)
end
_M.attribute_names = attribute_names


function _M.attribute_list(idx, counts)
    return {
        id = "urn:ngsi-ld:AttributeList:" .. idx.ds,
        type = "AttributeList",
        attributeList = attribute_names(idx, counts),
    }
end


-- attr_counts: type name -> attribute name -> number of entities of the dataset with it.
function _M.attribute_info(idx, counts, attr_counts, name)
    local total, type_names, ngsi_types, seen = 0, new_array(), new_array(), {}
    for _, tn in ipairs(types_with_entities(idx, counts)) do
        local ngsi = idx.types[tn].attributes[name]
        if ngsi then
            local n = (attr_counts[tn] or {})[name] or 0
            if n > 0 then
                total = total + n
                type_names[#type_names + 1] = tn
                if not seen[ngsi] then
                    seen[ngsi] = true
                    ngsi_types[#ngsi_types + 1] = ngsi
                end
            end
        end
    end
    if total == 0 then
        return nil
    end
    return {
        id = name, type = "Attribute", attributeName = name, attributeCount = total,
        attributeTypes = ngsi_types, typeNames = type_names,
    }
end


function _M.attributes_details(idx, counts, attr_counts)
    local out = new_array()
    for _, name in ipairs(attribute_names(idx, counts)) do
        local info = _M.attribute_info(idx, counts, attr_counts, name)
        if info then
            out[#out + 1] = info
        end
    end
    return out
end


-- ---------------------------------------------------------------------------------------------
-- Notification targets: allowlist and private ranges
-- ---------------------------------------------------------------------------------------------

local DEFAULT_PORTS = { http = 80, https = 443 }

-- Parses an absolute http(s) URL. `allow_wildcard` permits '*' in the host (allowlist entries).
function _M.parse_url(u, allow_wildcard)
    if type(u) ~= "string" or #u > 2048 or str_find(u, "[%s%z\1-\31\127\\]") then
        return nil, "invalid URL"
    end
    local scheme, rest = u:match("^([%a][%w+.-]*)://(.*)$")
    if not scheme then
        return nil, "invalid URL"
    end
    scheme = str_lower(scheme)
    if not DEFAULT_PORTS[scheme] then
        return nil, "only http and https are allowed"
    end
    local authority = rest:match("^[^/?#]*")
    local path = str_sub(rest, #authority + 1)
    if str_find(authority, "@", 1, true) then
        return nil, "user information in the URL is not allowed"
    end
    if str_find(authority, "%", 1, true) then
        return nil, "encoded characters in the host are not allowed"
    end
    local host, port
    if str_sub(authority, 1, 1) == "[" then
        host, port = authority:match("^(%[[^%]]+%])(.*)$")
        if not host then
            return nil, "invalid IPv6 address"
        end
        if port ~= "" then
            port = port:match("^:(%d+)$")
            if not port then
                return nil, "invalid port"
            end
        else
            port = nil
        end
    else
        host, port = authority:match("^([^:]*):(%d+)$")
        if not host then
            host = authority
            if str_find(host, ":", 1, true) then
                return nil, "invalid port"
            end
        end
    end
    host = str_lower(host)
    if host == "" then
        return nil, "the URL has no host"
    end
    if str_sub(host, 1, 1) ~= "[" then
        local chars = allow_wildcard and "^[a-z0-9.*-]+$" or "^[a-z0-9.-]+$"
        if not host:match(chars) then
            return nil, "the host contains a character that is not allowed"
        end
    end
    if port then
        port = tonumber(port)
        if not port or port < 1 or port > 65535 then
            return nil, "invalid port"
        end
    end
    local path_only = path:match("^[^?#]*")
    if path_only == "" then
        path_only = "/"
    end
    return {
        scheme = scheme,
        host = host,
        port = port,
        effective_port = port or DEFAULT_PORTS[scheme],
        path = path_only,
    }
end


local function ipv4_to_int(a, b, c, d)
    return ((a * 256 + b) * 256 + c) * 256 + d
end

-- Canonical dotted decimal only ("127.0.0.1"); returns the address as a number.
function _M.parse_ipv4(host)
    local a, b, c, d = host:match("^(%d+)%.(%d+)%.(%d+)%.(%d+)$")
    if not a then
        return nil
    end
    local parts = { a, b, c, d }
    for i, p in ipairs(parts) do
        if #p > 1 and str_sub(p, 1, 1) == "0" then
            return nil
        end
        local n = tonumber(p)
        if not n or n > 255 then
            return nil
        end
        parts[i] = n
    end
    return ipv4_to_int(parts[1], parts[2], parts[3], parts[4])
end


local IPV4_BLOCKED = {
    { "0.0.0.0", 8 }, { "10.0.0.0", 8 }, { "100.64.0.0", 10 }, { "127.0.0.0", 8 },
    { "169.254.0.0", 16 }, { "172.16.0.0", 12 }, { "192.0.0.0", 24 }, { "192.0.2.0", 24 },
    { "192.88.99.0", 24 }, { "192.168.0.0", 16 }, { "198.18.0.0", 15 },
    { "198.51.100.0", 24 }, { "203.0.113.0", 24 }, { "224.0.0.0", 4 }, { "240.0.0.0", 4 },
}
for _, r in ipairs(IPV4_BLOCKED) do
    r.base = _M.parse_ipv4(r[1])
    r.size = 2 ^ (32 - r[2])
end

function _M.ipv4_is_blocked(n)
    for _, r in ipairs(IPV4_BLOCKED) do
        if floor(n / r.size) == floor(r.base / r.size) then
            return true
        end
    end
    return false
end


-- Parses an IPv6 address (without brackets) into 8 numbers.
function _M.parse_ipv6(s)
    if type(s) ~= "string" or s == "" or str_find(s, "%", 1, true) then
        return nil
    end
    local v4_tail
    local head, tail4 = s:match("^(.*:)(%d+%.%d+%.%d+%.%d+)$")
    if head then
        v4_tail = _M.parse_ipv4(tail4)
        if not v4_tail then
            return nil
        end
        s = head .. "0:0"
    end
    if not s:match("^[0-9a-f:]+$") then
        return nil
    end
    local left, right = s, nil
    local dc = str_find(s, "::", 1, true)
    if dc then
        if str_find(s, "::", dc + 1, true) then
            return nil
        end
        left, right = str_sub(s, 1, dc - 1), str_sub(s, dc + 2)
    end
    local function groups(part)
        if part == "" then
            return {}
        end
        local out = {}
        for _, g in ipairs(split(part, ":")) do
            if g == "" or #g > 4 then
                return nil
            end
            out[#out + 1] = tonumber(g, 16)
        end
        return out
    end
    local lg, rg = groups(left), groups(right or "")
    if not lg or not rg then
        return nil
    end
    local out = {}
    if dc then
        local fill = 8 - #lg - #rg
        if fill < 1 then
            return nil
        end
        for _, g in ipairs(lg) do out[#out + 1] = g end
        for _ = 1, fill do out[#out + 1] = 0 end
        for _, g in ipairs(rg) do out[#out + 1] = g end
    else
        if #lg ~= 8 then
            return nil
        end
        out = lg
    end
    if v4_tail then
        out[7] = floor(v4_tail / 65536)
        out[8] = v4_tail % 65536
    end
    return out
end


function _M.ipv6_is_blocked(g)
    local first = g[1]
    -- ::/96 (unspecified, loopback, IPv4-compatible) and ::ffff:0:0/96 (IPv4-mapped)
    if g[1] == 0 and g[2] == 0 and g[3] == 0 and g[4] == 0 and g[5] == 0
            and (g[6] == 0 or g[6] == 0xffff) then
        return true
    end
    -- ::ffff:0:0/96 (IPv4-translated, SIIT, G-9)
    if g[1] == 0 and g[2] == 0 and g[3] == 0 and g[4] == 0 and g[5] == 0xffff and g[6] == 0 then
        return true
    end
    if first >= 0xfc00 and first <= 0xfdff then return true end   -- unique local fc00::/7
    if first >= 0xfe80 and first <= 0xfeff then return true end   -- link/site local
    if first >= 0xff00 then return true end                       -- multicast
    if first == 0x0064 and g[2] == 0xff9b then return true end    -- NAT64 64:ff9b::/96, /48
    if first == 0x0100 and g[2] == 0 and g[3] == 0 and g[4] == 0 then return true end
    if first == 0x2001 and (g[2] == 0x0db8 or g[2] == 0) then return true end  -- doc, Teredo
    if first == 0x2002 then return true end                       -- 6to4 (embeds IPv4)
    return false
end


local BLOCKED_SUFFIXES = { ".localhost", ".svc", ".cluster.local", ".local", ".internal",
                           ".localdomain", ".home.arpa", ".in-addr.arpa", ".ip6.arpa" }

-- A host the broker must never call: loopback, private and cluster names and addresses.
function _M.host_is_forbidden(host)
    if str_sub(host, 1, 1) == "[" then
        local g = _M.parse_ipv6(str_sub(host, 2, -2))
        if not g then
            return true, "invalid IPv6 address"
        end
        if _M.ipv6_is_blocked(g) then
            return true, "the target is in a private or reserved IPv6 range"
        end
        return false
    end
    if ends_with(host, ".") or str_find(host, "..", 1, true) then
        return true, "the host name is not allowed"
    end
    if host == "localhost" then
        return true, "localhost is not allowed"
    end
    for _, s in ipairs(BLOCKED_SUFFIXES) do
        if ends_with(host, s) then
            return true, "cluster-internal or local names are not allowed"
        end
    end
    if not str_find(host, ".", 1, true) then
        return true, "single-label host names are not allowed"
    end
    local v4 = _M.parse_ipv4(host)
    if v4 then
        if _M.ipv4_is_blocked(v4) then
            return true, "the target is in a private or reserved IPv4 range"
        end
        return false
    end
    -- A host whose last label is numeric is no DNS name: decimal, octal or hex IPv4 forms.
    local last = host:match("([^.]*)$")
    if last:match("^[0-9]+$") or last:match("^0x[0-9a-f]*$") then
        return true, "IPv4 addresses must be in dotted decimal form"
    end
    return false
end


-- A path with traversal or encoded dots or backslashes.
local function has_traversal(path)
    local p = str_lower(path)
    return str_find(p, "/%.%.?/") or str_find(p, "/%.%.?$") or str_find(p, "%.%.", 1)
        or str_find(p, "%%2[ef]") or str_find(p, "%%5c") or str_find(p, "\\", 1, true)
end


-- Parses one allowlist entry (E5, contract section 10): scheme://host[:port][/path]. A '*' in
-- the host must be a whole label; it matches one or more whole labels. Returns the parsed entry
-- with `labels`, or nil and the reason. The portal applies the same rules.
function _M.parse_allowlist_entry(entry_str)
    local entry, err = _M.parse_url(entry_str, true)
    if not entry then
        return nil, err
    end
    if has_traversal(entry.path) then
        return nil, "path traversal is not allowed"
    end
    local labels = split(entry.host, ".")
    for _, l in ipairs(labels) do
        if l == "" then
            return nil, "the host has an empty label"
        end
        if l ~= "*" and str_find(l, "*", 1, true) then
            return nil, "'*' must be a whole label of the host"
        end
    end
    entry.labels = labels
    return entry
end


-- Host labels against entry labels; '*' consumes one or more labels.
local function match_labels(tl, ti, el, ei)
    if ei > #el then
        return ti > #tl
    end
    if el[ei] == "*" then
        for k = ti, #tl do
            if match_labels(tl, k + 1, el, ei + 1) then
                return true
            end
        end
        return false
    end
    if ti > #tl or tl[ti] ~= el[ei] then
        return false
    end
    return match_labels(tl, ti + 1, el, ei + 1)
end


-- One allowlist entry: scheme, host with '*' for one or more whole labels, optional port,
-- path prefix. An invalid entry matches nothing.
function _M.match_allowlist_entry(target, entry_str)
    local entry = _M.parse_allowlist_entry(entry_str)
    if not entry then
        return false
    end
    if target.scheme ~= entry.scheme and not (target.scheme == "https" and entry.scheme == "http")
    then
        return false
    end
    if not match_labels(split(target.host, "."), 1, entry.labels, 1) then
        return false
    end
    if entry.port then
        if target.effective_port ~= entry.port then
            return false
        end
    elseif target.port and target.port ~= DEFAULT_PORTS[target.scheme] then
        return false
    end
    local ep = entry.path
    if ep ~= "/" then
        if str_sub(ep, -1) == "/" then
            if not starts_with(target.path, ep) then
                return false
            end
        elseif target.path ~= ep and not starts_with(target.path, ep .. "/") then
            return false
        end
    end
    return true
end


-- True when the host is an IP literal (no DNS lookup needed).
local function is_ip_literal(host)
    return str_sub(host, 1, 1) == "[" or _M.parse_ipv4(host) ~= nil
end
_M.is_ip_literal = is_ip_literal


-- Checks the form of a notification target and returns it parsed. The form errors are 403, as
-- the target rules of OPA. OPA decides the forbidden hosts, the allowlist and the resolved
-- addresses (D10).
function _M.parse_target(uri)
    local target, err = _M.parse_url(uri, false)
    if not target then
        return nil, 403, "notification target: " .. err
    end
    if has_traversal(target.path) then
        return nil, 403, "notification target: path traversal is not allowed"
    end
    return target
end


-- True when the plugin must resolve the host of `target` for OPA: a host name (no IP literal)
-- that is not forbidden and that matches an allowlist entry. This only avoids DNS lookups for
-- targets that OPA rejects anyway; OPA checks the allowlist again and rejects a host name without
-- addresses (fail closed). The portal and the shared test vectors use the same rules (G-14).
function _M.target_needs_lookup(target, allowlist)
    if type(target) ~= "table" or is_ip_literal(target.host) or _M.host_is_forbidden(target.host)
    then
        return false
    end
    for _, entry in ipairs(allowlist or {}) do
        if _M.match_allowlist_entry(target, entry) then
            return true
        end
    end
    return false
end


-- The rules without DNS, as OPA applies them: form, forbidden host, allowlist (shared test
-- vectors, t/target-cases.json).
function _M.check_notification_target(uri, allowlist)
    local target, st, r = _M.parse_target(uri)
    if not target then
        return nil, st, r
    end
    local forbidden, why = _M.host_is_forbidden(target.host)
    if forbidden then
        return nil, 403, "notification target: " .. why
    end
    for _, entry in ipairs(allowlist or {}) do
        if _M.match_allowlist_entry(target, entry) then
            return true
        end
    end
    return nil, 403, "notification target is not in the allowlist of the dataset"
end


-- ---------------------------------------------------------------------------------------------
-- Time
-- ---------------------------------------------------------------------------------------------

local function days_from_civil(y, m, d)
    y = m <= 2 and y - 1 or y
    local era = floor(y / 400)
    local yoe = y - era * 400
    local mp = (m + 9) % 12
    local doy = floor((153 * mp + 2) / 5) + d - 1
    local doe = yoe * 365 + floor(yoe / 4) - floor(yoe / 100) + doy
    return era * 146097 + doe - 719468
end

-- ISO 8601 date-time (UTC 'Z' or offset) -> seconds since the epoch.
function _M.parse_datetime(s)
    if type(s) ~= "string" then
        return nil
    end
    local y, mo, d, h, mi, sec, rest =
        s:match("^(%d%d%d%d)%-(%d%d)%-(%d%d)T(%d%d):(%d%d):(%d%d)(.*)$")
    if not y then
        return nil
    end
    local frac, tz = rest:match("^(%.%d+)(.*)$")
    if not frac then
        frac, tz = "", rest
    end
    local offset
    if tz == "Z" then
        offset = 0
    else
        local sign, oh, om = tz:match("^([+-])(%d%d):?(%d%d)$")
        if not sign then
            return nil
        end
        offset = (tonumber(oh) * 60 + tonumber(om)) * 60
        if sign == "-" then
            offset = -offset
        end
    end
    y, mo, d, h, mi, sec = tonumber(y), tonumber(mo), tonumber(d), tonumber(h), tonumber(mi),
        tonumber(sec)
    if mo < 1 or mo > 12 or d < 1 or d > 31 or h > 23 or mi > 59 or sec > 60 then
        return nil
    end
    local t = days_from_civil(y, mo, d) * 86400 + h * 3600 + mi * 60 + sec - offset
    if frac ~= "" then
        t = t + tonumber("0" .. frac)
    end
    return t
end


function _M.format_datetime(t)
    return os.date("!%Y-%m-%dT%H:%M:%SZ", floor(t))
end


-- ---------------------------------------------------------------------------------------------
-- Subscriptions
-- ---------------------------------------------------------------------------------------------

local SUBSCRIPTION_KEYS = {
    id = true, type = true, subscriptionName = true, description = true, entities = true,
    watchedAttributes = true, notificationTrigger = true, timeInterval = true, q = true,
    geoQ = true, csf = true, isActive = true, notification = true, expiresAt = true,
    throttling = true, temporalQ = true, scopeQ = true, lang = true, jsonldContext = true,
    ["@context"] = true, status = true,
}

local NOTIFICATION_KEYS = {
    attributes = true, sysAttrs = true, format = true, endpoint = true, status = true,
    timesSent = true, lastNotification = true, lastFailure = true, lastSuccess = true,
    showChanges = true, join = true, joinLevel = true,
}

local ENDPOINT_KEYS = {
    uri = true, accept = true, timeout = true, cooldown = true, receiverInfo = true,
    notifierInfo = true,
}

local function only_keys(t, allowed, what)
    if type(t) ~= "table" or is_array(t) then
        return nil, 400, what .. " must be a JSON object"
    end
    for k in pairs(t) do
        if not allowed[k] then
            return nil, 400, what .. " member " .. tostring(k) .. " is not allowed"
        end
    end
    return true
end


-- Checks the form of a subscription body and returns it with its facts for OPA (C11). opts:
--   mode         "create" or "patch"
--   owner        owner part of a new subscription ID ("anonymous" for anonymous clients)
--   path_id      subscription ID from the path (patch)
--   local_id     generated local ID (create without id)
-- Returns body (changed in place: a new ID on create) and facts:
--   { contexts, ids, id_patterns, selectors (parsed, for apply), id, jsonld_context, target
--     (the URI), parsed_target, expires_at }
-- OPA decides the @context and jsonldContext, the selectors, the ID of a new subscription, the
-- target and the lifetime (D10); finish_subscription applies the decision.
function _M.prepare_subscription(body, idx, opts)
    if type(body) ~= "table" or is_array(body) then
        return nil, 400, "a subscription must be a JSON object"
    end
    if _M.has_pause_entry(body) then
        return nil, 400, "receiverInfo key X-Civitas-Paused-By-Platform is reserved for the platform"
    end
    local ok, st, r = _M.check_keys(body)
    if not ok then
        return nil, st, r
    end
    ok, st, r = only_keys(body, SUBSCRIPTION_KEYS, "subscription")
    if not ok then
        return nil, st, r
    end
    local facts = { contexts = new_array(), ids = new_array(), id_patterns = new_array() }
    if body["@context"] ~= nil then
        facts.contexts, st, r = _M.context_urls(body["@context"])
        if not facts.contexts then
            return nil, st, r
        end
    end
    -- Q23: jsonldContext stays as the client sent it; _M.subscription_context sets the rest.
    if body.jsonldContext ~= nil then
        if type(body.jsonldContext) ~= "string" then
            return nil, 400, "jsonldContext is not a context of this dataset"
        end
        facts.jsonld_context = body.jsonldContext
    end
    if body.type ~= nil and body.type ~= "Subscription" then
        return nil, 400, "the type must be Subscription"
    end

    if opts.mode == "create" then
        if body.id == nil then
            body.id = _M.build_subscription_id(idx.ds, opts.owner, opts.local_id)
        elseif type(body.id) ~= "string" then
            return nil, 400, "the subscription ID must be a string"
        end
        facts.id = body.id
    elseif body.id ~= nil and body.id ~= opts.path_id then
        return nil, 400, "the subscription ID in the body differs from the ID in the path"
    end

    if body.entities ~= nil then
        local sel
        sel, st, r = _M.selector_facts(body.entities)
        if not sel then
            return nil, st, r
        end
        facts.ids, facts.id_patterns, facts.selectors = sel.ids, sel.id_patterns, sel
    elseif opts.mode == "create" then
        if body.watchedAttributes == nil then
            return nil, 400, "a subscription needs entities or watchedAttributes"
        end
        facts.default_selectors = true
    end

    if body.notification ~= nil then
        ok, st, r = only_keys(body.notification, NOTIFICATION_KEYS, "notification")
        if not ok then
            return nil, st, r
        end
        local join = body.notification.join
        if join ~= nil and join ~= "@none" then
            return nil, 400, "join in notifications is not supported"
        end
        local ep = body.notification.endpoint
        if ep ~= nil then
            ok, st, r = only_keys(ep, ENDPOINT_KEYS, "endpoint")
            if not ok then
                return nil, st, r
            end
            local target
            target, st, r = _M.parse_target(ep.uri)
            if not target then
                return nil, st, r
            end
            facts.target, facts.parsed_target = ep.uri, target
        elseif opts.mode == "create" then
            return nil, 400, "notification.endpoint is missing"
        end
    elseif opts.mode == "create" then
        return nil, 400, "notification is missing"
    end

    if body.expiresAt ~= nil then
        facts.expires_at = _M.parse_datetime(body.expiresAt)
        if not facts.expires_at then
            return nil, 400, "expiresAt must be an ISO 8601 date-time"
        end
    end
    return body, facts
end


-- Applies the OPA decision to a subscription body: the selectors are limited to the Dataset (or
-- one per type, when the client sent only watchedAttributes), and an anonymous subscription
-- expires at `decision.max_expires_at` at the latest (AC-31).
function _M.finish_subscription(body, idx, facts, decision)
    if facts.selectors then
        local ok, st, r = _M.apply_selectors(body.entities, idx.ds, facts.selectors)
        if not ok then
            return nil, st, r
        end
    elseif facts.default_selectors then
        body.entities = _M.selectors_for_types(idx)
    end
    local max = type(decision) == "table" and tonumber(decision.max_expires_at) or nil
    if max then
        if not facts.expires_at or facts.expires_at > max then
            body.expiresAt = _M.format_datetime(max)
        end
    end
    return body
end


-- Q23 (V-1): the @context of a subscription. The patched broker announces `jsonldContext` in
-- notifications and in GET without loading it, and compacts with the context of the request.
-- Thus both must be the same document, and `jsonldContext` must be the public URL that the
-- client uses. The target context is, in this order:
--   1. the jsonldContext of the client (the request context, if any, must be the same),
--   2. the one context of an entity type in the request (body @context or Link header),
--   3. create: the context of the type when the entity selectors name exactly one type of the
--      dataset; patch: the jsonldContext of `stored`, the stored subscription,
--   4. the core context.
-- Every entity selector (of the body, else of `stored`) must name the type of that context:
-- the broker expands the type with it, and an entity type is a term only in its own context
-- (D8). Else the subscription would never match (400).
-- `link_url` is the internal URL of the Link header (or nil), `slug` the named API of the
-- request. Changes body: jsonldContext is set to the public URL of the target below the named API
-- of the request, also when the client sent another accepted form: the plugin never passes a
-- client string to the broker, which writes jsonldContext into the Link header of the
-- notifications (X-2). @context is removed.
-- Returns the internal URL for the Link header (false for the core context: no Link header), or
-- nil, 400, reason.
function _M.subscription_context(body, idx, link_url, slug, mode, stored)
    local core_ctx = idx.core_context
    local requested = {}
    local function add(url)
        local n = _M.context_internal(idx, url)
        if n and n ~= core_ctx and requested[1] ~= n then
            requested[#requested + 1] = n
        end
    end
    local v = body["@context"]
    if type(v) == "string" then
        add(v)
    elseif type(v) == "table" then
        for _, item in ipairs(v) do
            add(item)
        end
    end
    if link_url then
        add(link_url)
    end
    if #requested > 1 then
        return nil, 400, "a subscription can use the @context of one entity type only"
    end
    local target
    if body.jsonldContext ~= nil then
        target = _M.context_internal(idx, body.jsonldContext)
        if not target then
            return nil, 400, "jsonldContext is not a @context of this dataset"
        end
        if requested[1] and requested[1] ~= target then
            return nil, 400, "the @context of the request and jsonldContext differ"
        end
    elseif requested[1] then
        target = requested[1]
    elseif mode == "create" then
        local only
        for _, sel in ipairs(body.entities or {}) do
            local t = type(sel) == "table" and idx.types[sel.type]
            if not t or (only and only ~= t) then
                only = nil
                break
            end
            only = t
        end
        target = only and _M.to_internal(idx, only.context_url)
    elseif type(stored) == "table" then
        target = _M.context_internal(idx, stored.jsonldContext)
    end
    target = target or core_ctx
    local target_type
    for name, t in pairs(idx.types) do
        if _M.to_internal(idx, t.context_url) == target then
            target_type = name
        end
    end
    local selectors = body.entities
    if selectors == nil and type(stored) == "table" then
        selectors = stored.entities
    end
    for _, sel in ipairs(type(selectors) == "table" and selectors or {}) do
        if type(sel) == "table" and sel.type ~= nil and sel.type ~= target_type then
            return nil, 400, "each entity selector must name the entity type of the @context of "
                .. "the subscription; create one subscription for each type"
        end
    end
    if target == core_ctx then
        body.jsonldContext = core_ctx
    else
        if not valid_slug(slug) then
            return nil, 400, "not an NGSI-LD path"
        end
        body.jsonldContext = _M.public_context_url(idx, slug,
            str_sub(target, #idx.internal_base + 2))
    end
    body["@context"] = nil
    if target == core_ctx then
        return false
    end
    return target
end


local function is_pause_entry(item)
    return type(item) == "table" and type(item.key) == "string"
        and str_lower((item.key:gsub("^%s+", ""):gsub("%s+$", ""))) == _M.PAUSE_KEY
end


-- The receiverInfo of a subscription as a list. The broker returns a single entry as an object,
-- and a client can send it that way, so both forms count (F-4). Returns the list, the endpoint
-- and true when the member is a single object.
local function receiver_info(sub)
    local n = type(sub) == "table" and sub.notification
    local ep = type(n) == "table" and n.endpoint
    local ri = type(ep) == "table" and ep.receiverInfo
    if type(ri) ~= "table" then
        return nil
    end
    if is_array(ri) then
        return ri, ep, false
    end
    return { ri }, ep, true
end


-- True when a subscription body has the platform pause entry (any letter case).
function _M.has_pause_entry(sub)
    local ri = receiver_info(sub)
    for _, item in ipairs(ri or {}) do
        if is_pause_entry(item) then
            return true
        end
    end
    return false
end


local function strip_one(sub)
    local ri, ep, single = receiver_info(sub)
    if not ri then
        return false
    end
    if single then
        if is_pause_entry(ri[1]) then
            ep.receiverInfo = nil
            return true
        end
        return false
    end
    local kept, changed = new_array(), false
    for _, item in ipairs(ri) do
        if is_pause_entry(item) then
            changed = true
        else
            kept[#kept + 1] = item
        end
    end
    if changed then
        ep.receiverInfo = #kept > 0 and kept or nil
    end
    return changed
end


-- Removes the platform pause entry from one subscription or a list. Returns true when it
-- changed.
function _M.strip_marker(body)
    if type(body) ~= "table" then
        return false
    end
    if is_array(body) then
        local changed = false
        for _, s in ipairs(body) do
            if strip_one(s) then
                changed = true
            end
        end
        return changed
    end
    return strip_one(body)
end


-- Read-only members of a notification. Scorpio rejects them in a PATCH.
local function is_read_only_notification_member(k)
    return k == "status" or k == "timesSent" or k == "timesFailed"
        or (type(k) == "string" and str_sub(k, 1, 4) == "last")
end


-- E7: a client PATCH with isActive removes the platform pause marker. Scorpio replaces the whole
-- notification member, so the PATCH must carry the full notification of the stored
-- subscription without the marker and without the read-only members. Returns that
-- notification, or nil when the stored subscription has no marker (nothing to change).
function _M.notification_without_marker(stored)
    if not _M.has_pause_entry(stored) then
        return nil
    end
    local n = {}
    for k, v in pairs(stored.notification) do
        if not is_read_only_notification_member(k) then
            n[k] = v
        end
    end
    strip_one({ notification = n })
    return n
end


-- The subscription IDs of a broker page, for the OPA decision (C11).
function _M.subscription_ids(list)
    local out = new_array()
    for _, s in ipairs(list or {}) do
        if type(s) == "table" and type(s.id) == "string" then
            out[#out + 1] = s.id
        end
    end
    return out
end


-- Keeps the subscriptions whose ID OPA allowed (visible_subscriptions) and removes the platform
-- pause marker from them.
function _M.keep_subscriptions(list, visible, out)
    local set = {}
    for _, id in ipairs(type(visible) == "table" and visible or {}) do
        set[id] = true
    end
    out = out or new_array()
    for _, s in ipairs(list or {}) do
        if type(s) == "table" and set[s.id] then
            strip_one(s)
            out[#out + 1] = s
        end
    end
    return out
end


-- limit/offset of the client on the filtered list.
function _M.paginate(list, args, max_limit)
    local limit, offset = 20, 0
    if args.limit ~= nil then
        limit = type(args.limit) == "string" and args.limit:match("^%d+$") and tonumber(args.limit)
        if not limit or limit > (max_limit or 1000) then
            return nil, 400, "limit must be an integer between 0 and " .. (max_limit or 1000)
        end
    end
    if args.offset ~= nil then
        offset = type(args.offset) == "string" and args.offset:match("^%d+$")
            and tonumber(args.offset)
        if not offset then
            return nil, 400, "offset must be a non-negative integer"
        end
    end
    local page = new_array()
    for i = offset + 1, math.min(#list, offset + limit) do
        page[#page + 1] = list[i]
    end
    return page, #list
end


return _M
