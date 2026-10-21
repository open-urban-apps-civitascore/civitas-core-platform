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

-- Pure rule logic of the ngsi-ld-guard plugin. No nginx API is used here, so that the rules can
-- be tested with a plain `resty` call. The plugin (../ngsi-ld-guard.lua) does the I/O.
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


-- Checks the decoded, normalized client path and returns the dataset slug and the segments
-- below `/ngsi-ld/v1/`.
function _M.parse_path(uri, ds)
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
    if path_ds ~= ds then
        return nil, 404, "dataset in the path does not match the route"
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
    return { slug = slug, segs = segs }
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

-- `id=a,b`: every id must have the prefix of the dataset.
function _M.check_ids(value, ds)
    if type(value) ~= "string" or value == "" then
        return nil, 400, "parameter id must be a list of entity IDs"
    end
    for _, id in ipairs(split(value, ",")) do
        if not _M.has_dataset_prefix(id, ds) then
            return nil, 400, "every entity ID must start with " .. _M.dataset_prefix(ds)
        end
    end
    return true
end


-- Escapes that mean the same in Java and in POSIX regular expressions and cannot hide a
-- parenthesis or a bracket from this scanner. `\Q...\E`, `\x..`, `\p{..}`, back-references and
-- similar constructs are rejected.
local SAFE_ESCAPES = {}
for c in ("dDwWsS.-:/\\()[]{}|^$*+?_"):gmatch(".") do
    SAFE_ESCAPES[c] = true
end

local MAX_ID_PATTERN = 256

-- Contract section 5. Returns the pattern the plugin sends: `^urn:ngsi-ld:<ds>:(?:<rest>)`.
function _M.check_id_pattern(pat, ds)
    local prefix = _M.dataset_prefix(ds)
    local msg = "idPattern must start with ^" .. prefix
    if type(pat) ~= "string" then
        return nil, 400, msg
    end
    if #pat > MAX_ID_PATTERN then
        return nil, 400, "idPattern is too long"
    end
    local want = "^" .. prefix
    local i, j = 1, 1
    while j <= #want do
        local wc, c = str_sub(want, j, j), str_sub(pat, i, i)
        if c == wc then
            i, j = i + 1, j + 1
        elseif c == "\\" and (wc == ":" or wc == "-") and str_sub(pat, i + 1, i + 1) == wc then
            i, j = i + 2, j + 1
        else
            return nil, 400, msg
        end
    end
    local rest = str_sub(pat, i)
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
    return "^" .. prefix .. "(?:" .. rest .. ")"
end


function _M.default_id_pattern(ds)
    return "^" .. _M.dataset_prefix(ds) .. ".*"
end


-- Parameters with a meaning for the boundary must appear at most once.
local SINGLE_PARAMS = { "id", "idPattern", "join", "joinLevel", "options", "format",
                        "count", "limit", "offset", "details", "type" }

local JOIN_VALUES = { flat = true, inline = true, ["@none"] = true }

-- Checks the common parameters (join, joinLevel, repeated keys). Works on a copy and returns it.
function _M.check_common_args(args, max_join_level)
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
    if out.joinLevel ~= nil then
        local lvl = type(out.joinLevel) == "string" and out.joinLevel:match("^%d+$")
            and tonumber(out.joinLevel)
        if not lvl then
            return nil, 400, "parameter joinLevel must be a non-negative integer"
        end
        if lvl > (max_join_level or 1) then
            return nil, 400, "joinLevel must not be above " .. tostring(max_join_level or 1)
        end
    end
    local ok, st, r = _M.check_pick_join(out)
    if not ok then
        return nil, st, r
    end
    return out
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


-- Scope of a query (GET /entities, GET /temporal/entities): ids, idPattern, default pattern.
function _M.scope_query_args(args, ds)
    if args.id ~= nil then
        local ok, st, r = _M.check_ids(args.id, ds)
        if not ok then
            return nil, st, r
        end
    end
    if args.idPattern ~= nil then
        local wrapped, st, r = _M.check_id_pattern(args.idPattern, ds)
        if not wrapped then
            return nil, st, r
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

-- Accepted: an accepted URL, or an array of accepted URLs. Inline contexts are rejected.
function _M.check_context_value(v, idx)
    if type(v) == "string" then
        if _M.context_internal(idx, v) then
            return true
        end
        return nil, 400, "@context is not a context of this dataset"
    end
    if type(v) == "table" and is_array(v) and #v > 0 then
        for _, item in ipairs(v) do
            if not _M.context_internal(idx, item) then
                return nil, 400, "@context is not a context of this dataset"
            end
        end
        return true
    end
    return nil, 400, "@context must be a URL or a list of URLs"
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


-- Checks every link value of the request Link header(s). Every value with rel=context must point
-- to an accepted context; at most one is allowed. Other link values are dropped. Returns the
-- new header value (internal form), or false when no context link remains.
function _M.check_link_header(value, idx)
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
                    if not _M.context_internal(idx, url) then
                        return nil, 400, "the @context link is not a context of this dataset"
                    end
                    context_url = url
                end
            end
        end
    end
    if not context_url then
        return false
    end
    return _M.link_value(_M.to_internal(idx, context_url))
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
                -- checked by check_context_value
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


local function validate_instance(name, raw, decls, key_values, partial, validator)
    if raw == _M.null then
        return nil, 400, "attribute " .. name .. " has no value"
    end
    if partial and not key_values and is_metadata_only(raw) then
        return true
    end
    local last_reason
    for _, d in ipairs(decls) do
        local ngsi, value, structured = _M.normalize_attribute(raw, d.ngsi, key_values)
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


-- Validates an entity body. opts:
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
    if e["@context"] ~= nil then
        ok, st, r = _M.check_context_value(e["@context"], idx)
        if not ok then
            return nil, st, r
        end
    end
    local ds = idx.ds
    if e.id ~= nil or opts.mode == "create" then
        if not _M.has_dataset_prefix(e.id, ds) then
            return nil, 400, "the entity ID must start with " .. _M.dataset_prefix(ds)
        end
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
            if type(tn) ~= "string" or not idx.types[tn] then
                return nil, 400, "entity type " .. tostring(tn) .. " is not a type of this dataset"
            end
        end
    elseif opts.mode ~= "partial" then
        return nil, 400, "the entity type is missing"
    end
    -- G-3: the type part of the ID (C1, urn:ngsi-ld:<ds>:<entityType>:<localId>) must be an entity
    -- type of the dataset and, when the body names types, one of them. Otherwise a later write
    -- without @context gets the context of the wrong type (AC-43).
    local entity_id = e.id or opts.path_id
    if entity_id ~= nil then
        local id_type = _M.type_from_id(entity_id, ds)
        if not id_type or not idx.types[id_type] then
            return nil, 400, "the entity ID must have the form " .. _M.dataset_prefix(ds)
                .. "<entityType>:<id> with an entity type of this dataset"
        end
        if type_names then
            local found = false
            for _, tn in ipairs(type_names) do
                if tn == id_type then
                    found = true
                end
            end
            if not found then
                return nil, 400, "the type part of the entity ID (" .. id_type
                    .. ") is not one of the entity types of the entity"
            end
        else
            -- H-6: a fragment without type (PATCH /entities/{id}/attrs) is checked against the
            -- type in the ID, not against all types of the dataset.
            type_names = { id_type }
        end
    end
    if e.scope ~= nil and type(e.scope) ~= "string" and not is_array(e.scope) then
        return nil, 400, "scope must be a string or a list of strings"
    end
    for name, raw in pairs(e) do
        if not ENTITY_MEMBERS[name] then
            ok, st, r = _M.validate_attribute(name, raw, _M.decls_for(idx, name, type_names), {
                key_values = opts.key_values,
                partial = opts.mode == "partial",
                validator = opts.validator,
            })
            if not ok then
                return nil, st, r
            end
        end
    end
    if opts.mode ~= "partial" and type_names then
        for _, tn in ipairs(type_names) do
            for _, req in ipairs(idx.types[tn].required or {}) do
                if e[req] == nil then
                    return nil, 400, "required attribute " .. req .. " is missing"
                end
            end
        end
    end
    return true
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


-- Validates the body of PATCH/PUT /entities/{id}/attrs/{attr}: one attribute fragment.
-- `opts.id` is the entity ID of the path. The attribute is checked against the type in the ID,
-- also when the request has a Link header or an @context (H-6).
function _M.validate_attribute_fragment(name, body, idx, opts)
    if type(body) ~= "table" or is_array(body) then
        return nil, 400, "an attribute fragment must be a JSON object"
    end
    local id_type = _M.type_from_id(opts.id, idx.ds)
    if not id_type or not idx.types[id_type] then
        return nil, 400, "the entity ID must have the form " .. _M.dataset_prefix(idx.ds)
            .. "<entityType>:<id> with an entity type of this dataset"
    end
    local ok, st, r = _M.check_keys(body)
    if not ok then
        return nil, st, r
    end
    if body["@context"] ~= nil then
        ok, st, r = _M.check_context_value(body["@context"], idx)
        if not ok then
            return nil, st, r
        end
    end
    local copy = {}
    for k, v in pairs(body) do
        if k ~= "@context" then
            copy[k] = v
        end
    end
    return _M.validate_attribute(name, copy, _M.decls_for(idx, name, { id_type }), opts)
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


-- Splits a batch into the valid items (forwarded to the broker) and error entries.
-- opts.add_context: give every entity without @context the context of its type (E4).
-- Returns valid (list of items), valid_ids, errors, and true when a context was added.
function _M.split_batch(op, list, idx, opts)
    local valid, valid_ids, errors, added = new_array(), {}, {}, false
    local mode = "create"
    if op == "update" or op == "merge" or (op == "upsert" and opts.update_only) then
        mode = "partial"
    end
    for _, item in ipairs(list) do
        if op == "delete" then
            if _M.has_dataset_prefix(item, idx.ds) then
                valid[#valid + 1] = item
                valid_ids[#valid_ids + 1] = item
            else
                errors[#errors + 1] = error_entry(item,
                    "the entity ID must start with " .. _M.dataset_prefix(idx.ds))
            end
        else
            local id = type(item) == "table" and item.id or nil
            local ok, _, reason
            if mode == "partial" and not _M.has_dataset_prefix(id, idx.ds) then
                ok, reason = nil, "the entity ID must start with " .. _M.dataset_prefix(idx.ds)
            else
                ok, _, reason = _M.validate_entity(item, idx, {
                    mode = mode, key_values = opts.key_values, validator = opts.validator,
                })
            end
            if ok and opts.add_context then
                local set
                set, _, reason = _M.add_default_context(item, idx)
                if set == nil then
                    ok = nil
                elseif set then
                    added = true
                end
            end
            if ok then
                valid[#valid + 1] = item
                valid_ids[#valid_ids + 1] = id
            else
                errors[#errors + 1] = error_entry(id, reason)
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

-- Every selector must have an id with the prefix, or an idPattern that passes the rule; a
-- selector without both gets the default pattern. Changes the list in place.
function _M.scope_selectors(list, ds)
    if type(list) ~= "table" or not is_array(list) or #list == 0 then
        return nil, 400, "entities must be a non-empty list"
    end
    for _, sel in ipairs(list) do
        if type(sel) ~= "table" or is_array(sel) then
            return nil, 400, "an entity selector must be a JSON object"
        end
        for k in pairs(sel) do
            if not SELECTOR_KEYS[k] then
                return nil, 400, "entity selector member " .. tostring(k) .. " is not allowed"
            end
        end
        if sel.id ~= nil then
            if not _M.has_dataset_prefix(sel.id, ds) then
                return nil, 400, "every entity ID must start with " .. _M.dataset_prefix(ds)
            end
        end
        if sel.idPattern ~= nil then
            local wrapped, st, r = _M.check_id_pattern(sel.idPattern, ds)
            if not wrapped then
                return nil, st, r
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

function _M.scope_query_body(body, idx)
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
    if body["@context"] ~= nil then
        ok, st, r = _M.check_context_value(body["@context"], idx)
        if not ok then
            return nil, st, r
        end
    end
    if body.type ~= nil and body.type ~= "Query" then
        return nil, 400, "the query type must be Query"
    end
    if body.entities ~= nil then
        ok, st, r = _M.scope_selectors(body.entities, idx.ds)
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

-- H-1: the filter fails closed. It decides "own Dataset" only from an `id` (or an object
-- reference) that starts with the Dataset prefix. Everything embedded below a Relationship that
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

local function is_own(t, ds)
    return is_object(t) and type(t.id) == "string" and _M.has_dataset_prefix(t.id, ds)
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

local function is_own_ref(v, ds)
    if not is_ref(v) then
        return false
    end
    for _, item in ipairs(type(v) == "string" and { v } or v) do
        if not _M.has_dataset_prefix(item, ds) then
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
local function filter_members(v, ds, rels, skip)
    local changed = false
    for k, sub in pairs(v) do
        if type(sub) == "table" and not DATA_MEMBERS[k] and not (skip and skip[k]) then
            local nv, c = filter_attr(sub, ds, rels, false)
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

local function filter_list_relationship(v, ds, rels)
    local clean = v.objectList ~= nil or v.entityList ~= nil
    if v.objectList ~= nil then
        if not is_array(v.objectList) then
            clean = false
        else
            for _, item in ipairs(v.objectList) do
                local ref = list_ref(item)
                if not ref or not _M.has_dataset_prefix(ref, ds) then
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
                if not is_own(item, ds) then
                    clean = false
                end
            end
        end
    end
    if clean then
        local changed = false
        for _, item in ipairs(v.entityList or EMPTY) do
            if filter_inline_entity(item, ds, rels) then
                changed = true
            end
        end
        if filter_members(v, ds, rels, LIST_MEMBERS) then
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
            if is_own(item, ds) then
                filter_inline_entity(item, ds, rels)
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

local function filter_relationship(v, ds, rels)
    if v.type == "ListRelationship" or v.objectList ~= nil or v.entityList ~= nil then
        return filter_list_relationship(v, ds, rels)
    end
    local obj, ent = v.object, v.entity
    local clean = obj ~= nil or ent ~= nil
    if obj ~= nil and not is_own_ref(obj, ds) and not is_own(obj, ds) then
        clean = false
    end
    if ent ~= nil then
        if is_array(ent) then
            for _, item in ipairs(ent) do
                if not is_own(item, ds) then
                    clean = false
                end
            end
        elseif not is_own(ent, ds) then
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
            if filter_inline_entity(item, ds, rels) then
                changed = true
            end
        end
        if filter_members(v, ds, rels, REL_MEMBERS) then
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
filter_attr = function(v, ds, rels, rel_name)
    if type(v) ~= "table" then
        return v, false
    end
    if is_array(v) then
        local out, changed = new_array(), false
        for _, item in ipairs(v) do
            local nv, c = filter_attr(item, ds, rels, rel_name)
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
        return filter_relationship(v, ds, rels)
    end
    if is_entity(v) or (rel_name and not is_attr_struct(v)) then
        -- keyValues form: the Relationship value is the embedded entity
        if is_own(v, ds) then
            return v, filter_inline_entity(v, ds, rels)
        end
        if type(v.id) == "string" then
            return v.id, true
        end
        return REMOVE, true
    end
    return v, filter_members(v, ds, rels, nil)
end


filter_inline_entity = function(e, ds, rels)
    if not is_object(e) then
        return false
    end
    local names = rel_names_of(e, rels)
    local changed = false
    for k, v in pairs(e) do
        if not ENTITY_MEMBERS[k] and type(v) == "table" then
            local nv, c = filter_attr(v, ds, rels, names[k] == true)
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


-- A top-level element stays when its `id` has the own prefix. Without join an element without
-- `id` stays too (the query is scoped to the Dataset, and `pick` can drop the `id`); with join
-- (`joined`) it is removed (H-1).
local function keep_top(e, ds, joined)
    if type(e) == "table" and type(e.id) == "string" then
        return _M.has_dataset_prefix(e.id, ds)
    end
    return not joined
end


-- Filters an entity response (one entity or a list, also GeoJSON):
-- * top-level elements of another dataset are removed (join=flat; also a safety net),
-- * with inline=true, everything embedded below a Relationship without an own-prefix id is
--   replaced by the object reference.
-- `joined`: the request had join or joinLevel. `rels`: idx.rels (Relationship names).
-- Returns the new body and whether it changed, or nil, true, reason when a single entity of
-- the answer cannot be checked.
function _M.filter_entities(body, ds, inline, joined, rels)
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
            if not keep_top(f, ds, joined) then
                changed = true
            else
                if inline and type(f) == "table" and filter_inline_entity(f.properties, ds, rels)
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
        if not keep_top(body, ds, joined) then
            return nil, true, "the GeoJSON feature is not an entity of this dataset"
        end
        if inline then
            changed = filter_inline_entity(body.properties, ds, rels)
        end
        return body, changed
    end
    if is_array(body) then
        local kept = new_array()
        for _, e in ipairs(body) do
            if not keep_top(e, ds, joined) then
                changed = true
            else
                if inline and filter_inline_entity(e, ds, rels) then
                    changed = true
                end
                kept[#kept + 1] = e
            end
        end
        return kept, changed
    end
    if not keep_top(body, ds, joined) then
        return nil, true, "the entity is not an entity of this dataset"
    end
    if inline then
        changed = filter_inline_entity(body, ds, rels)
    end
    return body, changed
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
        data, changed, reason = _M.filter_entities(data, opts.dataset_id, opts.inline,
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


-- True when one resolved address (A or AAAA answer) is in a blocked range. An address that
-- cannot be parsed counts as blocked.
function _M.address_is_blocked(addr)
    if type(addr) ~= "string" then
        return true
    end
    local v4 = _M.parse_ipv4(addr)
    if v4 then
        return _M.ipv4_is_blocked(v4)
    end
    local g = _M.parse_ipv6(str_lower(addr))
    if not g then
        return true
    end
    return _M.ipv6_is_blocked(g)
end


-- E2 (F-1): resolves the host name and rejects private, cluster-internal and reserved
-- addresses. `resolve(host)` returns a list of address strings, or nil and an error. No
-- answer or an error rejects the target (fail closed).
function _M.check_resolved_target(host, resolve)
    if is_ip_literal(host) then
        return true
    end
    local ok, addrs, err = pcall(resolve, host)
    if not ok then
        addrs, err = nil, addrs
    end
    if type(addrs) ~= "table" or #addrs == 0 then
        -- The resolver error stays out of the answer: it can name the cluster DNS (R-20). The
        -- plugin logs it.
        return nil, 403, "notification target: the host name cannot be resolved"
    end
    for _, a in ipairs(addrs) do
        if _M.address_is_blocked(a) then
            return nil, 403,
                "notification target: the host name resolves to a private or reserved address"
        end
    end
    return true
end


-- Returns true when the broker may send notifications to `uri`. With `resolve` (see
-- check_resolved_target) the host name is also resolved.
function _M.check_notification_target(uri, allowlist, resolve)
    local target, err = _M.parse_url(uri, false)
    if not target then
        return nil, 403, "notification target: " .. err
    end
    if has_traversal(target.path) then
        return nil, 403, "notification target: path traversal is not allowed"
    end
    local forbidden, why = _M.host_is_forbidden(target.host)
    if forbidden then
        return nil, 403, "notification target: " .. why
    end
    for _, entry in ipairs(allowlist or {}) do
        if _M.match_allowlist_entry(target, entry) then
            if resolve then
                return _M.check_resolved_target(target.host, resolve)
            end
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


-- Checks and completes a subscription body. opts:
--   mode         "create" or "patch"
--   ds, owner    dataset and owner ("anonymous" for anonymous clients)
--   anonymous    true for an anonymous client
--   path_id      subscription ID from the path (patch)
--   local_id     generated local ID (create without id)
--   now          current time (seconds)
--   max_lifetime maximum lifetime of anonymous subscriptions (seconds)
--   allowlist    notification allowlist of the dataset
--   resolve      optional DNS lookup function(host) -> list of addresses (E2)
-- Returns the body (changed in place).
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
    if body["@context"] ~= nil then
        ok, st, r = _M.check_context_value(body["@context"], idx)
        if not ok then
            return nil, st, r
        end
    end
    -- Q23: jsonldContext stays as the client sent it; _M.subscription_context sets the rest.
    if body.jsonldContext ~= nil and not _M.context_internal(idx, body.jsonldContext) then
        return nil, 400, "jsonldContext is not a context of this dataset"
    end
    if body.type ~= nil and body.type ~= "Subscription" then
        return nil, 400, "the type must be Subscription"
    end

    local ds = idx.ds
    if opts.mode == "create" then
        if body.id ~= nil then
            local prefix = _M.subscription_owner_prefix(ds, opts.owner)
            if not starts_with(body.id, prefix)
                    or not str_sub(body.id, #prefix + 1):match(LOCAL_ID_PATTERN) then
                return nil, 400, "the subscription ID must have the form " .. prefix
                    .. "<localId>"
            end
        else
            body.id = _M.build_subscription_id(ds, opts.owner, opts.local_id)
        end
    elseif body.id ~= nil and body.id ~= opts.path_id then
        return nil, 400, "the subscription ID in the body differs from the ID in the path"
    end

    if body.entities ~= nil then
        ok, st, r = _M.scope_selectors(body.entities, ds)
        if not ok then
            return nil, st, r
        end
    elseif opts.mode == "create" then
        if body.watchedAttributes == nil then
            return nil, 400, "a subscription needs entities or watchedAttributes"
        end
        body.entities = _M.selectors_for_types(idx)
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
            ok, st, r = _M.check_notification_target(ep.uri, opts.allowlist, opts.resolve)
            if not ok then
                return nil, st, r
            end
        elseif opts.mode == "create" then
            return nil, 400, "notification.endpoint is missing"
        end
    elseif opts.mode == "create" then
        return nil, 400, "notification is missing"
    end

    if body.expiresAt ~= nil and not _M.parse_datetime(body.expiresAt) then
        return nil, 400, "expiresAt must be an ISO 8601 date-time"
    end
    if opts.anonymous then
        local max = opts.now + opts.max_lifetime
        local t = body.expiresAt and _M.parse_datetime(body.expiresAt)
        if not t or t > max then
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


-- Owner check for GET/PATCH/DELETE /subscriptions/{id}. Returns "owner", "foreign" (same
-- dataset, other owner) or nil (other dataset or no subscription ID of the platform).
function _M.subscription_access(id, ds, owner)
    if not starts_with(id, _M.subscription_prefix(ds)) then
        return nil
    end
    if owner and starts_with(id, _M.subscription_owner_prefix(ds, owner)) then
        return "owner"
    end
    return "foreign"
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


-- Keeps the subscriptions of the dataset, and of the owner unless `owner` is nil (manager).
function _M.filter_subscriptions(list, ds, owner)
    local prefix = owner and _M.subscription_owner_prefix(ds, owner)
        or _M.subscription_prefix(ds)
    local out = new_array()
    for _, s in ipairs(list or {}) do
        if type(s) == "table" and starts_with(s.id, prefix) then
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
