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
-- Each Dataset is one tenant of the broker, so the broker keeps the Datasets apart. The functions
-- here parse and normalize requests and validate them (input validation): form, values, the
-- entity types, attributes and @context documents of the Dataset, the notification target
-- against the allowlist of the API, the history switch. They also apply the rewrites. OPA decides
-- only who may use which subscription (package civitas.ngsild, contract C11).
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
local tab_sort = table.sort
local tab_concat = table.concat
local floor = math.floor

local _M = {}

_M.CONTEXT_REL = "http://www.w3.org/ns/json-ld#context"
_M.ERROR_BASE = "https://uri.etsi.org/ngsi-ld/errors/"
-- The core context v1.9, the same as in the Pipelines, the config adapter and the broker.
_M.CORE_CONTEXT = "https://uri.etsi.org/ngsi-ld/v1/ngsi-ld-core-context-v1.9.jsonld"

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
-- Subscription IDs (contract section 2)
-- ---------------------------------------------------------------------------------------------

-- The owner is part of the subscription ID: urn:ngsi-ld:Subscription:<owner>:<local ID>. It must
-- not contain ':' (an owner "a" must not match the IDs of an owner "a:b"). A logged-in user must
-- not be named "anonymous".
function _M.valid_owner(owner, anonymous)
    if anonymous then
        return owner == "anonymous"
    end
    return type(owner) == "string" and owner ~= "anonymous"
        and #owner <= 255 and owner:match("^[A-Za-z0-9._-]+$") ~= nil
end


local LOCAL_ID_PATTERN = "^[A-Za-z0-9._~-]+$"

function _M.build_subscription_id(owner, local_id)
    return "urn:ngsi-ld:Subscription:" .. owner .. ":" .. local_id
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


-- Checks the decoded, normalized client path and returns the slug and the segments below
-- `/ngsi-ld/v1/`. The route has only paths of its own Dataset.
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

-- Checks the common parameters. Entity maps (a feature of distributed queries) are not
-- supported, as the endpoint entityMap.
function _M.check_common_args(args)
    if (args or {}).entityMap ~= nil then
        return nil, 400, "entity maps are not supported"
    end
    return true
end


local TEMPORAL_METHODS = { temporal_query = "GET", temporal_entity = "GET",
                          temporal_query_post = "POST" }

-- The Temporal API (AC-21 to AC-23): 503 when the history is off for the Dataset, else 405 for a
-- method other than GET (POST for the query through POST): the Temporal API is read-only.
function _M.check_temporal(kind, method, history_enabled)
    local allowed = TEMPORAL_METHODS[kind]
    if not allowed then
        return true
    end
    if history_enabled ~= true then
        return nil, 503, "the history is not available for this dataset"
    end
    if method ~= allowed then
        return nil, 405, "the temporal API is read-only"
    end
    return true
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
        types = {},          -- type name -> { name, context_url, attributes, value_schemas, required }
        type_names = {},     -- in configuration order
        attrs = {},          -- attribute name -> list of { type_name, ngsi, schema }
        core_context = _M.CORE_CONTEXT,
        contexts = {},       -- internal @context URLs of the entity types
        type_of_context = {},  -- internal @context URL -> entity type name
        context_ids = {},    -- context ID <URN>:<entity type> -> its internal @context URL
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
        idx.type_names[#idx.type_names + 1] = et.type
        add_context(et.context_url)
        if type(et.context_url) == "string" then
            idx.type_of_context[et.context_url] = et.type
        end
        for name, ngsi in pairs(t.attributes) do
            local list = idx.attrs[name]
            if not list then
                list = {}
                idx.attrs[name] = list
            end
            list[#list + 1] = { type_name = et.type, ngsi = ngsi, schema = t.value_schemas[name] }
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
-- rejected. contexts_mappable checks that every URL is a context of the Dataset.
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


-- True when every URL is a context of the Dataset (the core context, or the internal or public
-- URL of a context of an entity type of the Dataset), so that it has an internal form.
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
-- link values are dropped. Returns its URL, or false when there is no context link. The plugin
-- rejects a URL that is not a context of the Dataset and sends link_value(to_internal(url)).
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
-- header of the broker. They hold the internal broker path.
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
                -- checked by context_urls and contexts_mappable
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

-- An NGSI-LD DateTime: UTC with Z, seconds, at most six fraction digits, and no year 0000, which
-- the history of the broker cannot store.
local function is_ngsi_ld_date_time(s)
    local y, frac = s:match("^(%d%d%d%d)%-%d%d%-%d%dT%d%d:%d%d:%d%d(.-)Z$")
    if not y or y == "0000" or not FORMATS["date-time"](s) then
        return false
    end
    return frac == "" or frac:match("^%.%d%d?%d?%d?%d?%d?$") ~= nil
end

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

-- The value members of the attributes that link entities. Only they may carry `objectType`, the
-- entity type of the target, which the broker needs to follow the link (join).
local LINK_VALUE_KEYS = { object = true, objectList = true }

-- `objectType`: an entity type name or a non-empty list of them.
local function object_type_names(v)
    if type(v) == "string" then
        return { v }
    end
    if type(v) == "table" and is_array(v) and #v > 0 then
        for _, item in ipairs(v) do
            if type(item) ~= "string" then
                return nil
            end
        end
        return v
    end
    return nil
end

local function check_members(name, raw, value_key, partial)
    for k, v in pairs(raw) do
        local link_type = k == "objectType" and LINK_VALUE_KEYS[value_key]
        if k ~= "type" and k ~= value_key and not ATTRIBUTE_METADATA[k] and not link_type
                and not (partial and k == "instanceId") then
            return nil, 400, "attribute " .. name .. " has the member " .. tostring(k)
                .. ", which the Data structure does not define"
        end
        if link_type then
            if not object_type_names(v) then
                return nil, 400, "the objectType of attribute " .. name
                    .. " must be an entity type or a list of entity types"
            end
        elseif k == "observedAt" then
            if type(v) ~= "string" or not is_ngsi_ld_date_time(v) then
                return nil, 400, "the observedAt of attribute " .. name
                    .. " is not a UTC date-time (YYYY-MM-DDThh:mm:ss[.ssssss]Z)"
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


-- The entity types that the attributes of `t` name in `objectType` (members in `skip` are no
-- attributes), sorted and without doubles. Each must be an entity type of the Dataset. Returns
-- the list, or nil, 400, reason.
local function object_types_of(t, idx, skip)
    local seen, list = {}, new_array()
    local function add(raw)
        if type(raw) ~= "table" or is_array(raw) or raw.objectType == nil then
            return
        end
        for _, tn in ipairs(object_type_names(raw.objectType) or {}) do
            if not seen[tn] then
                seen[tn] = true
                list[#list + 1] = tn
            end
        end
    end
    for name, raw in pairs(t) do
        if not (skip and skip[name]) then
            if is_instance_list(raw) then
                for _, inst in ipairs(raw) do
                    add(inst)
                end
            else
                add(raw)
            end
        end
    end
    tab_sort(list)
    for _, tn in ipairs(list) do
        if not idx.types[tn] then
            return nil, 400, "objectType " .. tn .. " is not an entity type of this dataset"
        end
    end
    return list
end


-- The internal URLs of the accepted contexts of a request, in their order: `urls` (the body)
-- or `link_url` (the Link header).
local function context_order(idx, urls, link_url)
    local order = new_array()
    for _, url in ipairs(urls or {}) do
        order[#order + 1] = _M.context_internal(idx, url)
    end
    if link_url then
        order[#order + 1] = _M.context_internal(idx, link_url)
    end
    return order
end


-- The entity type whose context defines the attribute `name` for the broker: the last context
-- in `order` whose type declares it, because a later JSON-LD context redefines a term.
local function defining_type(idx, order, name)
    local found
    for _, url in ipairs(order) do
        local tn = idx.type_of_context[url]
        if tn and idx.types[tn].attributes[name] then
            found = tn
        end
    end
    return found
end


-- The types whose declarations of `name` apply: the types of the entity, else the type whose
-- context of the request defines it, else (no context) all types of the Dataset.
local function decl_types_for(idx, name, type_names, order)
    if type_names or #order == 0 then
        return type_names
    end
    local tn = defining_type(idx, order, name)
    return tn and { tn } or {}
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


-- A write names its contexts in one place: the broker expands it with one of them, and the
-- closed world is checked against the same one.
local MIXED_CONTEXT = "send the @context either in the body or as a Link header, not both"


-- Checks an entity body and returns its facts: { id, types, attributes, contexts, object_types }.
-- The form, the values, and the closed world of the Dataset (check_entity) are checked. opts:
--   mode         "create" (id, type and required attributes needed), "replace" (type and required
--                attributes needed, id optional), "partial" (fragment, nothing required)
--   path_id      the ID from the path; a body id must be equal
--   key_values   keyValues/simplified form
--   validator    function(schema, value) -> ok, err
--   link_url     internal URL of the Link header, or nil; a body @context with it gets 400, and it
--                selects the declarations an attribute of a fragment without a type is checked
--                against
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
        if opts.link_url then
            return nil, 400, MIXED_CONTEXT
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
    -- A fragment without type (PATCH /entities/{id}) is checked against the type whose @context
    -- of the request defines each attribute, else against all types of the Dataset.
    if e.scope ~= nil and type(e.scope) ~= "string" and not is_array(e.scope) then
        return nil, 400, "scope must be a string or a list of strings"
    end
    local order = context_order(idx, contexts, opts.link_url)
    local attributes = new_array()
    for name, raw in pairs(e) do
        if not ENTITY_MEMBERS[name] then
            attributes[#attributes + 1] = name
            local decls = _M.decls_for(idx, name, decl_types_for(idx, name, type_names, order))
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
    local object_types = new_array()
    if not opts.key_values then
        object_types, st, r = object_types_of(e, idx, ENTITY_MEMBERS)
        if not object_types then
            return nil, st, r
        end
    end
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
    local fact = { id = e.id, types = types, attributes = attributes, contexts = contexts,
                   object_types = object_types }
    ok, st, r = _M.check_entity(fact, idx)
    if not ok then
        return nil, st, r
    end
    return fact
end


-- The closed world of the Dataset for one written entity (AC-14 to AC-20, AC-43): every @context
-- is a context of the Dataset, every entity type is a type of the Dataset, and every attribute is
-- declared for the types of the entity (for all types of the Dataset when the entity names no
-- type). Returns true, or nil, 400, reason.
function _M.check_entity(fact, idx)
    if not _M.contexts_mappable(fact.contexts, idx) then
        return nil, 400, "@context is not a context of this dataset"
    end
    local unknown = {}
    for _, tn in ipairs(fact.types or {}) do
        if not idx.types[tn] then
            unknown[#unknown + 1] = tostring(tn)
        end
    end
    if #unknown > 0 then
        tab_sort(unknown)
        return nil, 400, "entity type " .. unknown[1] .. " is not a type of this dataset"
    end
    local names = fact.types and #fact.types > 0 and fact.types or nil
    for _, name in ipairs(fact.attributes or {}) do
        local decls = _M.decls_for(idx, name, names)
        if not decls or #decls == 0 then
            return nil, 400, "attribute " .. name .. " is not defined for this dataset"
        end
    end
    return true
end


-- The internal @context URLs of the entity types `names`, in their order, without doubles.
-- Returns nil, 400, reason when a name is not an entity type of the dataset.
local function type_contexts(idx, names)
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
    return list
end


-- The only entity type of the Dataset as a list, or nil when the Dataset has several.
local function only_type(idx)
    if #idx.type_names == 1 then
        return { idx.type_names[1] }
    end
    return nil
end

local NO_CONTEXT = "the entity type is missing and the dataset has several entity types; "
    .. "send @context or a Link header"


-- E4 (AC-43): a write without @context and without a Link header gets the context of its
-- entity type (internal form). The types come from the body (`types`, the facts of the body),
-- else the Dataset must have exactly one type. An attribute fragment (`fragment`) has no entity
-- type of its own. Sets obj["@context"]; returns true when it set it, false when the body has its
-- own @context, or nil, 400, reason for a missing or unknown type.
function _M.add_default_context(obj, idx, types, fragment)
    if type(obj) ~= "table" or is_array(obj) or obj["@context"] ~= nil then
        return false
    end
    local names = not fragment and entity_types_of(obj)
    if not names and types and #types > 0 then
        names = types
    end
    names = names or only_type(idx)
    if not names then
        return nil, 400, NO_CONTEXT
    end
    local list, st, r = type_contexts(idx, names)
    if not list then
        return nil, st, r
    end
    obj["@context"] = #list == 1 and list[1] or list
    return true
end


-- Writes and deletes on /entities/{id}/attrs[/{attr}] without a context: the Link header with
-- the context (internal form) of the entity type: of `types` (the body), else of the only type
-- of the Dataset. The broker then expands the attribute names with the vocabulary of the type,
-- also for a DELETE without body. A Link header has one context, so the first type counts.
-- Returns the Link header value, or nil, 400, reason.
function _M.default_context_link(idx, types)
    if type(types) ~= "table" or #types == 0 then
        types = only_type(idx)
    end
    if not types then
        return nil, 400, NO_CONTEXT
    end
    local list, st, r = type_contexts(idx, types)
    if not list then
        return nil, st, r
    end
    return _M.link_value(list[1])
end


-- The contexts of a write must define every name it uses (AC-43), else the broker expands the
-- name with the default vocabulary: the entity types of the body, the types named in
-- `objectType`, and each attribute with the context of a type that declares it for the entity.
-- The core context alone defines none of them. A later context redefines the names it shares
-- with an earlier one, so the context of the entity type comes after the others. The contexts
-- are those of the body (`fact.contexts`) or of the Link header (`link_url`); without both, the
-- context the plugin adds (add_default_context, default_context_link) counts. Returns true, or
-- nil, 400, reason.
function _M.check_contexts(fact, idx, link_url)
    local typed = fact.types and #fact.types > 0
    local order = context_order(idx, fact.contexts, link_url)
    if #order == 0 then
        local names = typed and fact.types or only_type(idx)
        if not names then
            return true    -- the plugin answers NO_CONTEXT when it adds the context
        end
        for _, tn in ipairs(names) do
            order[#order + 1] = _M.to_internal(idx, idx.types[tn].context_url)
        end
    end
    local have = {}
    for _, url in ipairs(order) do
        have[url] = true
    end
    local function defined(tn)
        return have[_M.to_internal(idx, idx.types[tn].context_url)] == true
    end
    local own = {}
    for _, tn in ipairs(fact.types or {}) do
        if not defined(tn) then
            return nil, 400, "the @context of the request does not define the entity type " .. tn
                .. "; send the @context of " .. tn
        end
        own[tn] = true
    end
    for _, name in ipairs(fact.attributes or {}) do
        local tn = defining_type(idx, order, name)
        if not tn then
            return nil, 400, "the @context of the request does not define the attribute "
                .. name .. "; send the @context of its entity type"
        end
        if typed and not own[tn] then
            return nil, 400, "the @context of " .. tn .. " redefines the attribute " .. name
                .. "; send the @context of the entity type last"
        end
    end
    for _, tn in ipairs(fact.object_types or {}) do
        if not defined(tn) then
            return nil, 400, "the @context of the request does not define the entity type " .. tn
                .. " of objectType; send the @context of " .. tn .. " as well"
        end
    end
    return true
end


-- Checks the body of PATCH/PUT /entities/{id}/attrs/{attr}: one attribute fragment, and returns
-- its facts (as validate_entity). The attribute must be declared for a type of the Dataset, and
-- its value must be valid for one of these declarations.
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
        if opts.link_url then
            return nil, 400, MIXED_CONTEXT
        end
    end
    local copy = {}
    for k, v in pairs(body) do
        if k ~= "@context" then
            copy[k] = v
        end
    end
    local decls = _M.decls_for(idx, name,
        decl_types_for(idx, name, nil, context_order(idx, contexts, opts.link_url)))
    if decls and #decls > 0 then
        ok, st, r = _M.validate_attribute(name, copy, decls, opts)
        if not ok then
            return nil, st, r
        end
    end
    local attributes = new_array()
    attributes[1] = name
    local object_types
    object_types, st, r = object_types_of({ [name] = copy }, idx)
    if not object_types then
        return nil, st, r
    end
    local fact = { types = new_array(), attributes = attributes, contexts = contexts,
                   object_types = object_types }
    ok, st, r = _M.check_entity(fact, idx)
    if not ok then
        return nil, st, r
    end
    return fact
end


-- ---------------------------------------------------------------------------------------------
-- Batch operations
-- ---------------------------------------------------------------------------------------------

-- Checks every item of a batch and returns the entity facts, in the order of the items, or nil,
-- 400, reason for the first invalid item: a batch is
-- valid as a whole or not at all. A batch delete is a list of entity IDs and has no facts. Every
-- other item names its entity type, so that its attributes can be validated.
function _M.batch_facts(op, list, opts)
    local facts = new_array()
    local mode = "create"
    if op == "update" or op == "merge" or (op == "upsert" and opts.update_only) then
        mode = "partial"
    end
    for i, item in ipairs(list) do
        if op == "delete" then
            if type(item) ~= "string" then
                return nil, 400, "a batch delete needs a list of entity IDs"
            end
        else
            local fact, st, reason = _M.validate_entity(item, opts.idx, {
                mode = mode, key_values = opts.key_values, validator = opts.validator,
                link_url = opts.link_url,
            })
            if fact and fact.id == nil then
                fact, st, reason = nil, 400, "the entity ID is missing"
            end
            if fact and fact.types == nil then
                fact, st, reason = nil, 400, "the entity type is missing"
            end
            if fact then
                local ok
                ok, st, reason = _M.check_contexts(fact, opts.idx, opts.link_url)
                if not ok then
                    fact = nil
                end
            end
            if not fact then
                return nil, st, "entry " .. i .. ": " .. tostring(reason)
            end
            facts[#facts + 1] = fact
        end
    end
    return facts
end


-- ---------------------------------------------------------------------------------------------
-- Entity selectors (POST /entityOperations/query, subscriptions)
-- ---------------------------------------------------------------------------------------------

local SELECTOR_KEYS = { id = true, idPattern = true, type = true }

-- Checks the form of entity selectors: a non-empty list of objects with id, idPattern and type.
function _M.check_selectors(list)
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
        if sel.id ~= nil and type(sel.id) ~= "string" then
            return nil, 400, "the id of an entity selector must be a string"
        end
        if sel.idPattern ~= nil and type(sel.idPattern) ~= "string" then
            return nil, 400, "the idPattern of an entity selector must be a string"
        end
    end
    return true
end


-- POST /entityOperations/query body.
local QUERY_KEYS = {
    type = true, entities = true, attrs = true, pick = true, omit = true, q = true, geoQ = true,
    csf = true, temporalQ = true, scopeQ = true, lang = true, ["@context"] = true,
}

-- Checks the form of a query body and returns its facts: { contexts }.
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
    if body.entities ~= nil then
        ok, st, r = _M.check_selectors(body.entities)
        if not ok then
            return nil, st, r
        end
    end
    return { contexts = contexts }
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
-- Notification targets
-- ---------------------------------------------------------------------------------------------

local DEFAULT_PORTS = { http = 80, https = 443 }

-- Parses an absolute http(s) URL. `wildcard` permits '*' in the host (allowlist entries).
function _M.parse_url(u, wildcard)
    if type(u) ~= "string" or #u > 2048 or str_find(u, "[%s%z\1-\31\127-\255\\]") then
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
        if not host:match(wildcard and "^[a-z0-9.*-]+$" or "^[a-z0-9.-]+$") then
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


-- A path with traversal or encoded dots or backslashes.
local function has_traversal(path)
    local p = str_lower(path)
    return str_find(p, "/%.%.?/") or str_find(p, "/%.%.?$") or str_find(p, "%.%.", 1)
        or str_find(p, "%%2[ef]") or str_find(p, "%%5c") or str_find(p, "\\", 1, true)
end


-- One allowlist entry (E5): scheme://host[:port][/path]. A '*' in the host is a whole label and
-- matches one or more whole labels of the target. The portal checks the entries when the API is
-- saved (NotificationAllowlistPattern); an entry that does not parse here matches nothing.
local function parse_entry(entry)
    local e = _M.parse_url(entry, true)
    if not e or has_traversal(e.path) then
        return nil
    end
    e.labels = split(e.host, ".")
    for _, l in ipairs(e.labels) do
        if l == "" or (l ~= "*" and str_find(l, "*", 1, true)) then
            return nil
        end
    end
    return e
end


-- Whether the labels t[ti..] of the target host match the labels p[pi..] of the entry.
local function labels_match(t, ti, p, pi)
    if pi > #p then
        return ti > #t
    end
    if p[pi] == "*" then
        for k = ti, #t do
            if t[k] == "" then
                return false
            end
            if labels_match(t, k + 1, p, pi + 1) then
                return true
            end
        end
        return false
    end
    return ti <= #t and t[ti] == p[pi] and labels_match(t, ti + 1, p, pi + 1)
end


-- Whether the path of the target is the path of the entry: below it when the entry path ends with
-- '/', else the same path or below it.
local function path_matches(path, ep)
    if ep == "/" then
        return true
    end
    if str_sub(ep, -1) == "/" then
        return starts_with(path, ep)
    end
    return path == ep or starts_with(path, ep .. "/")
end


local function entry_matches(t, e)
    local scheme_ok = t.scheme == e.scheme or (t.scheme == "https" and e.scheme == "http")
    local port_ok
    if e.port then
        port_ok = t.effective_port == e.port
    else
        port_ok = t.port == nil or t.port == DEFAULT_PORTS[t.scheme]
    end
    return scheme_ok and port_ok and labels_match(split(t.host, "."), 1, e.labels, 1)
        and path_matches(t.path, e.path)
end


-- Checks a notification target (AC-29, AC-30): its form (400) and that an entry of the allowlist
-- of the API allows it (403). The host is not resolved. Returns the parsed target, or nil,
-- status, reason.
function _M.check_target(uri, allowlist)
    if type(uri) == "string" and str_find(uri, "#", 1, true) then
        return nil, 400, "notification target: a fragment is not allowed"
    end
    local target, err = _M.parse_url(uri)
    if not target then
        return nil, 400, "notification target: " .. err
    end
    if has_traversal(target.path) then
        return nil, 400, "notification target: path traversal is not allowed"
    end
    for _, entry in ipairs(allowlist or {}) do
        local e = parse_entry(entry)
        if e and entry_matches(target, e) then
            return target
        end
    end
    return nil, 403, "notification target is not in the allowlist of the API"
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
    watchedAttributes = true, notificationTrigger = true, q = true,
    geoQ = true, csf = true, isActive = true, notification = true, expiresAt = true,
    throttling = true, temporalQ = true, scopeQ = true, lang = true, jsonldContext = true,
    ["@context"] = true, status = true,
}

-- The members an owner may change. The entity type and the @context stay: the broker keeps the
-- context URL of the notifications. An unchanged ID, type or context may be repeated.
local PATCH_KEYS = {
    description = true, isActive = true, expiresAt = true, watchedAttributes = true,
    notification = true, id = true, type = true, jsonldContext = true, ["@context"] = true,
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


-- Checks a subscription body: its form, its @context (a context of the Dataset) and its
-- notification target (check_target). opts:
--   mode         "create" or "patch"
--   owner        owner part of a new subscription ID ("anonymous" for anonymous clients)
--   path_id      subscription ID from the path (patch)
--   local_id     generated local ID (create without id)
--   allowlist    the notification allowlist of the API
-- Returns body (changed in place: a new ID on create) and facts:
--   { contexts, id, jsonld_context, target (the URI), expires_at }
-- OPA decides the ID of a new subscription (its owner) and the lifetime of an anonymous one;
-- finish_subscription applies the decision. subscription_context checks jsonldContext.
function _M.prepare_subscription(body, idx, opts)
    if type(body) ~= "table" or is_array(body) then
        return nil, 400, "a subscription must be a JSON object"
    end
    -- A timeInterval subscription notifies without a change of the data, also while the Dataset
    -- is not released. Only subscriptions on changes are supported.
    if body.timeInterval ~= nil then
        return nil, 400, "timeInterval subscriptions are not supported; subscribe to changes"
    end
    local ok, st, r = _M.check_keys(body)
    if not ok then
        return nil, st, r
    end
    ok, st, r = only_keys(body, SUBSCRIPTION_KEYS, "subscription")
    if not ok then
        return nil, st, r
    end
    if opts.mode == "patch" then
        local names = {}
        for k in pairs(body) do
            if not PATCH_KEYS[k] then
                names[#names + 1] = tostring(k)
            end
        end
        if #names > 0 then
            tab_sort(names)
            return nil, 400, "the subscription member " .. names[1] .. " cannot be changed; "
                .. "create a new subscription"
        end
    end
    local facts = { contexts = new_array() }
    if body["@context"] ~= nil then
        facts.contexts, st, r = _M.context_urls(body["@context"])
        if not facts.contexts then
            return nil, st, r
        end
        if not _M.contexts_mappable(facts.contexts, idx) then
            return nil, 400, "@context is not a context of this dataset"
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
            body.id = _M.build_subscription_id(opts.owner, opts.local_id)
        elseif type(body.id) ~= "string" then
            return nil, 400, "the subscription ID must be a string"
        end
        facts.id = body.id
    elseif body.id ~= nil and body.id ~= opts.path_id then
        return nil, 400, "the subscription ID in the body differs from the ID in the path"
    end

    if body.entities ~= nil then
        ok, st, r = _M.check_selectors(body.entities)
        if not ok then
            return nil, st, r
        end
    elseif opts.mode == "create" and body.watchedAttributes == nil then
        return nil, 400, "a subscription needs entities or watchedAttributes"
    end

    if body.notification ~= nil then
        ok, st, r = only_keys(body.notification, NOTIFICATION_KEYS, "notification")
        if not ok then
            return nil, st, r
        end
        local ep = body.notification.endpoint
        if ep ~= nil then
            ok, st, r = only_keys(ep, ENDPOINT_KEYS, "endpoint")
            if not ok then
                return nil, st, r
            end
            ok, st, r = _M.check_target(ep.uri, opts.allowlist)
            if not ok then
                return nil, st, r
            end
            facts.target = ep.uri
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


-- Applies the OPA decision to a subscription body: an anonymous subscription expires at
-- `decision.max_expires_at` at the latest (AC-31).
function _M.finish_subscription(body, facts, decision)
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
-- client uses. On create the target context is, in this order:
--   1. the jsonldContext of the client (the request context, if any, must be the same),
--   2. the one context of an entity type in the request (body @context or Link header),
--   3. the context of the type when the entity selectors name exactly one type of the dataset,
--   4. the core context.
-- Every entity selector must name the type of that context: the broker expands the type with it,
-- and an entity type is a term only in its own context (D8). Else the subscription would never
-- match (400). On a change (patch) the context of `stored`, the stored subscription, stays; a
-- request context must be the same.
-- `link_url` is the internal URL of the Link header (or nil), `slug` the named API of the
-- request. Changes body on create: jsonldContext is set to the public URL of the target below the
-- named API of the request, also when the client sent another accepted form: the plugin never
-- passes a client string to the broker, which writes jsonldContext into the Link header of the
-- notifications (X-2). On a change jsonldContext is removed. @context is always removed.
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
    if mode == "patch" then
        -- The broker rejects jsonldContext in a change and compacts with the Link context, so
        -- the stored context goes as Link and the body keeps no context member.
        -- A new Data structure version gives the entity type a new context ID; the broker keeps
        -- the old jsonldContext, so such a subscription cannot be changed.
        local target = _M.context_internal(idx, stored.jsonldContext)
        if not target then
            return nil, 400, "the @context of the subscription is no @context of this dataset "
                .. "any more; create a new subscription"
        end
        local changed = requested[1] ~= nil and requested[1] ~= target
        if body.jsonldContext ~= nil then
            changed = changed or _M.context_internal(idx, body.jsonldContext) ~= target
        end
        if changed then
            return nil, 400, "the @context of a subscription cannot change; create a new "
                .. "subscription"
        end
        body.jsonldContext = nil
        body["@context"] = nil
        if target == core_ctx then
            return false
        end
        return target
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
    else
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
    end
    target = target or core_ctx
    local target_type
    for name, t in pairs(idx.types) do
        if _M.to_internal(idx, t.context_url) == target then
            target_type = name
        end
    end
    local selectors = type(body.entities) == "table" and body.entities or {}
    for _, sel in ipairs(selectors) do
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


-- The subscription IDs of a broker page, for the OPA decision (C11): which of them the client sees.
function _M.subscription_ids(list)
    local out = new_array()
    for _, s in ipairs(list or {}) do
        if type(s) == "table" and type(s.id) == "string" then
            out[#out + 1] = s.id
        end
    end
    return out
end


-- Keeps the subscriptions whose ID OPA allowed (visible_subscriptions).
function _M.keep_subscriptions(list, visible, out)
    local set = {}
    for _, id in ipairs(type(visible) == "table" and visible or {}) do
        set[id] = true
    end
    out = out or new_array()
    for _, s in ipairs(list or {}) do
        if type(s) == "table" and set[s.id] then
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