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

-- ngsi-ld-guard: enforces the boundary between Datasets on an NGSI-LD named API route.
--
-- All Datasets share one tenant of the NGSI-LD broker (Scorpio). The boundary is the Dataset in
-- the entity ID (urn:ngsi-ld:<datasetId>:...) and in the subscription ID. OPA decides the
-- Permissions before this plugin runs (opa: priority 2001). This plugin decides only the Dataset
-- boundary and the form of the requests (spec epic-295 lean, section 11.4; contract section 4).
--
-- The rules are in apisix/plugins/ngsi-ld-guard/rules.lua. This file does the I/O.

local core   = require("apisix.core")
local http   = require("resty.http")
local lrucache = require("resty.lrucache")
local rules  = require("apisix.plugins.ngsi-ld-guard.rules")

local ngx      = ngx
local type     = type
local pairs    = pairs
local ipairs   = ipairs
local tonumber = tonumber
local pcall    = pcall
local require  = require
local unpack   = unpack
local tab_concat = table.concat

-- Own cjson instance: no escaped '/', arrays keep their type, numbers with 16 digits.
local cjson = require("cjson.safe").new()
cjson.encode_number_precision(16)
cjson.encode_escape_forward_slash(false)
cjson.decode_array_with_array_mt(true)
rules.array_mt = cjson.array_mt
rules.null = cjson.null

local plugin_name = "ngsi-ld-guard"

local ATTRIBUTE_TYPES = {
    "Property", "Relationship", "GeoProperty", "LanguageProperty", "JsonProperty",
    "ListProperty", "ListRelationship", "VocabProperty",
}

local schema = {
    type = "object",
    properties = {
        dataset_id = {
            type = "string",
            pattern = "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$",
        },
        broker_url = { type = "string", pattern = "^https?://[^/]+$" },
        -- Public prefix of the Dataset: <api base>/v1/datasets/<dataset_id> (D1).
        context_public_base = { type = "string" },
        -- Internal base of the @context documents: <base>/<URN>:<entity type>. Only Scorpio, NiFi and this
        -- plugin load them; APISIX does not route to it (D7).
        context_internal_base = { type = "string" },
        core_context = {
            type = "string",
            default = "https://uri.etsi.org/ngsi-ld/v1/ngsi-ld-core-context-v1.9.jsonld",
        },
        entity_types = {
            type = "array",
            minItems = 1,
            items = {
                type = "object",
                properties = {
                    type = { type = "string", pattern = "^[A-Za-z0-9_-]+$" },
                    context_url = { type = "string", minLength = 1 },
                    attributes = {
                        type = "object",
                        patternProperties = {
                            ["^[A-Za-z0-9_-]+$"] = { type = "string", enum = ATTRIBUTE_TYPES },
                        },
                        additionalProperties = false,
                    },
                    value_schemas = { type = "object" },
                    required = { type = "array", items = { type = "string" } },
                },
                required = { "type", "context_url", "attributes" },
            },
        },
        notification_allowlist = { type = "array", items = { type = "string" } },
        anonymous_max_lifetime_seconds = { type = "integer", minimum = 1, default = 3600 },
        max_join_level = { type = "integer", minimum = 0, default = 1 },
        history_enabled = { type = "boolean", default = false },
        opa_url = { type = "string", pattern = "^https?://" },
        opa_policy = { type = "string", default = "civitas/authz/decision" },
        max_body_bytes = { type = "integer", minimum = 1, default = 1048576 },
        max_batch_entities = { type = "integer", minimum = 1, default = 1000 },
        max_response_bytes = { type = "integer", minimum = 1, default = 10485760 },
        timeout_ms = { type = "integer", minimum = 1, default = 10000 },
        resolve_targets = { type = "boolean", default = true },
        -- R-43 (AC-55, AC-56): "Enable subscriptions" of this named API. Off: no create, no
        -- change of subscriptions; reading and deleting stay possible.
        subscriptions_enabled = { type = "boolean", default = false },
    },
    required = { "dataset_id", "broker_url", "entity_types" },
}

local _M = {
    version = 0.1,
    priority = 1990,
    name = plugin_name,
    schema = schema,
}


function _M.check_schema(conf)
    return core.schema.check(schema, conf)
end


-- The index of a configuration is built once per configuration object.
local index_cache = setmetatable({}, { __mode = "k" })

local function get_index(conf)
    local idx = index_cache[conf]
    if not idx then
        idx = rules.build_index(conf)
        index_cache[conf] = idx
    end
    return idx
end


local function validator(value_schema, value)
    return core.schema.check(value_schema, value)
end


-- Internal @context URLs in a response become the public URL below the named API of the
-- request (D1). Before the path is known (no slug) nothing is rewritten.
local function to_public(conf, ctx, s)
    local slug = ctx.ngsi_guard and ctx.ngsi_guard.slug
    if type(s) ~= "string" or not slug or not conf.context_internal_base
            or conf.context_internal_base == "" or not conf.context_public_base then
        return s
    end
    return rules.replace_plain(s, conf.context_internal_base .. "/",
        conf.context_public_base .. "/" .. slug .. "/ngsi-ld/v1/jsonldContexts/")
end


-- -----------------------------------------------------------------------------------------------
-- Responses
-- -----------------------------------------------------------------------------------------------

local function own_response(conf, ctx, status, body, headers)
    ctx.ngsi_guard.own_response = true
    for k, v in pairs(headers or {}) do
        core.response.set_header(k, v)
    end
    if body == nil then
        return core.response.exit(status)
    end
    core.response.set_header("Content-Type", "application/json")
    local encoded = cjson.encode(body)
    if encoded == nil then
        core.log.error("ngsi-ld-guard: the response cannot be encoded")
        return core.response.exit(502, '{"type":"' .. rules.ERROR_BASE .. 'InternalError",'
            .. '"title":"response could not be checked"}')
    end
    return core.response.exit(status, to_public(conf, ctx, encoded))
end


local ERROR_TYPES = {
    [400] = "BadRequestData", [403] = "OperationNotSupported", [404] = "ResourceNotFound",
    [405] = "OperationNotSupported", [413] = "BadRequestData", [502] = "InternalError",
    [503] = "OperationNotSupported",
}

local ERROR_TITLES = {
    [400] = "Bad request", [403] = "Forbidden", [404] = "Not found",
    [405] = "Method not allowed", [413] = "Request too large",
    [502] = "response could not be checked",
    [503] = "Not available",
}

-- Every denial is logged (ADR 032, 034): no payload, only the reason.
local function deny(conf, ctx, status, reason, err_type, title)
    local g = ctx.ngsi_guard or {}
    core.log.warn(core.json.encode({
        decision = "deny",
        plugin = plugin_name,
        dataset_id = conf.dataset_id,
        sub = g.sub or "anonymous",
        method = ngx.req.get_method(),
        path = ctx.var.uri,
        reason = reason,
    }))
    ctx.ngsi_guard = g
    return own_response(conf, ctx, status, rules.problem(status,
        err_type or ERROR_TYPES[status] or "BadRequestData",
        title or ERROR_TITLES[status] or "Error", reason))
end


-- -----------------------------------------------------------------------------------------------
-- Request helpers
-- -----------------------------------------------------------------------------------------------

-- `sub` of the token. openid-connect sets X-Userinfo after it has validated the token and
-- removes a client value first; the plugin_config also clears it before openid-connect runs.
local function get_sub(ctx)
    local h = core.request.header(ctx, "X-Userinfo")
    if type(h) ~= "string" or h == "" then
        return nil
    end
    local b64 = h:gsub("-", "+"):gsub("_", "/")
    local pad = #b64 % 4
    if pad > 0 then
        b64 = b64 .. string.rep("=", 4 - pad)
    end
    local raw = ngx.decode_base64(b64)
    local claims = raw and cjson.decode(raw)
    if type(claims) == "table" and type(claims.sub) == "string" and claims.sub ~= "" then
        return claims.sub
    end
    return nil
end


-- The query the broker gets is always rebuilt from the checked arguments.
local function set_args(ctx, args)
    core.request.set_uri_args(ctx, args)
    local up = ctx.var.upstream_uri
    if type(up) == "string" and up ~= "" then
        local path = up:match("^[^?]*")
        local qs = ngx.encode_args(args)
        ctx.var.upstream_uri = qs ~= "" and (path .. "?" .. qs) or path
    end
end


local function read_body(conf, ctx)
    local body, err = core.request.get_body(conf.max_body_bytes, ctx)
    if err then
        return nil, 413, "the request body is too large"
    end
    if not body or body == "" then
        return nil, 400, "the request body is missing"
    end
    local data = cjson.decode(body)
    if data == nil then
        return nil, 400, "the request body is not valid JSON", "InvalidRequest"
    end
    return data, body
end


-- The body goes to the broker as given. Context URLs are rewritten before, only in the
-- @context members (rules.internal_contexts), never in other strings (R-7).
local function set_body(body_string)
    ngx.req.set_body_data(body_string)
end


-- One HTTP call of the plugin (broker, OPA). The body is read only up to max_response_bytes
-- (Content-Length and the real size). Returns {status, headers, body}, or nil, err and
-- too_large (true when the answer is larger than the cap: fail closed, 502).
local function http_call(conf, url, params)
    local httpc = http.new()
    httpc:set_timeout(conf.timeout_ms or 10000)
    local parsed, err = httpc:parse_uri(url, false)
    if not parsed then
        return nil, err
    end
    local scheme, host, port, path = unpack(parsed)
    local ok
    ok, err = httpc:connect({ scheme = scheme, host = host, port = port })
    if not ok then
        return nil, err
    end
    params.path = path
    local res
    res, err = httpc:request(params)
    if not res then
        httpc:close()
        return nil, err
    end
    local body, too_large
    body, err, too_large = rules.read_limited(res.headers["Content-Length"], res.body_reader,
        conf.max_response_bytes or 10485760)
    if not body then
        httpc:close()
        return nil, err, too_large
    end
    httpc:set_keepalive()
    return { status = res.status, headers = res.headers, body = body }
end


local function broker_request(conf, ctx, method, rest, query, body, extra_headers)
    local headers = {
        ["Accept"] = "application/json",
    }
    local link = core.request.header(ctx, "Link")
    if link then
        headers["Link"] = link
    end
    for k, v in pairs(extra_headers or {}) do
        headers[k] = v
    end
    local res, err, too_large = http_call(conf, conf.broker_url .. "/ngsi-ld/v1/" .. rest, {
        method = method,
        query = query,
        body = body,
        headers = headers,
    })
    if not res then
        core.log.error("ngsi-ld-guard: broker request failed: ", err)
    end
    return res, err, too_large
end


-- The answer when a broker call failed: 502 when the answer was too large to check, else 503.
local function deny_broker(conf, ctx, too_large)
    if too_large then
        return deny(conf, ctx, 502, "the broker response is larger than max_response_bytes",
            "InternalError")
    end
    return deny(conf, ctx, 503, "the broker is not available")
end


-- G-2: a response that crosses the Dataset boundary (entities, also with join or as GeoJSON,
-- and a subscription) is fetched here and filtered before the client gets it. When it cannot
-- be checked (not JSON, cannot be decoded or encoded), the client gets 502 and never the
-- unfiltered body. This is not done in the body filter, because there the status of the
-- response is already sent and cannot become 502.
local FORWARDED_RESPONSE_HEADERS = { "Content-Type", "Content-Language", "NGSILD-Results-Count" }

local function forward_filtered(conf, ctx, kind, args, body)
    local g = ctx.ngsi_guard
    local segs = {}
    for i, seg in ipairs(g.segs) do
        segs[i] = ngx.escape_uri(seg)
    end
    local headers = { ["Accept"] = core.request.header(ctx, "Accept") or "application/json" }
    if body then
        headers["Content-Type"] = core.request.header(ctx, "Content-Type") or "application/json"
    end
    local res, _, too_large = broker_request(conf, ctx, ngx.req.get_method(),
        tab_concat(segs, "/"), args, body, headers)
    if not res then
        return deny_broker(conf, ctx, too_large)
    end
    local out, reason = rules.filter_response(kind, res.status, res.headers["Content-Type"],
        res.body, { dataset_id = conf.dataset_id, inline = g.inline, joined = g.joined,
                    rels = get_index(conf).rels }, cjson)
    if out == nil then
        return deny(conf, ctx, 502, reason, "InternalError", "response could not be checked")
    end
    g.own_response = true
    for _, h in ipairs(FORWARDED_RESPONSE_HEADERS) do
        if res.headers[h] then
            core.response.set_header(h, res.headers[h])
        end
    end
    -- H-4: broker links rel=next/prev hold the internal path; they are removed.
    local link = rules.strip_paging_links(res.headers["Link"])
    if type(link) == "table" then
        local list = {}
        for i, v in ipairs(link) do
            list[i] = to_public(conf, ctx, v)
        end
        core.response.set_header("Link", list)
    elseif link then
        core.response.set_header("Link", to_public(conf, ctx, link))
    end
    if out == "" then
        return core.response.exit(res.status)
    end
    return core.response.exit(res.status, to_public(conf, ctx, out))
end


-- Second OPA decision: may this client manage all subscriptions of the Dataset? Same input as
-- the opa plugin, with the path of the subscription-management pseudo endpoint and GET.
local function is_manager(conf, ctx)
    local g = ctx.ngsi_guard
    if g.manager ~= nil then
        return g.manager
    end
    g.manager = false
    if not conf.opa_url or not g.sub then
        return false
    end
    local path = "/v1/datasets/" .. conf.dataset_id .. "/" .. g.slug
        .. "/ngsi-ld/v1/subscription-management"
    local input
    local ok, helper = pcall(require, "apisix.plugins.opa.helper")
    if ok and type(helper) == "table" and helper.build_opa_input then
        local built_ok, built = pcall(helper.build_opa_input,
            { with_route = true, with_service = true }, ctx, "http")
        if built_ok then
            input = built
        end
    end
    if not input then
        input = { input = {
            type = "http",
            request = {
                scheme = core.request.get_scheme(ctx),
                host = core.request.get_host(ctx),
                headers = core.request.headers(ctx),
                query = core.request.get_uri_args(ctx),
            },
            var = {},
            route = ctx.matched_route and core.table.deepcopy(ctx.matched_route).value,
        } }
    end
    input.input.request.path = path
    input.input.request.method = "GET"
    input.input.var = input.input.var or {}
    input.input.var.uri = path

    local res, err = http_call(conf, conf.opa_url .. "/v1/data/" .. conf.opa_policy, {
        method = "POST",
        body = core.json.encode(input),
        headers = { ["Content-Type"] = "application/json" },
    })
    if not res or res.status ~= 200 then
        core.log.error("ngsi-ld-guard: OPA manager decision failed: ", err or res.status)
        return false
    end
    local data = cjson.decode(res.body)
    g.manager = type(data) == "table" and type(data.result) == "table"
        and data.result.allow == true
    return g.manager
end


-- -----------------------------------------------------------------------------------------------
-- DNS lookup of notification targets (E2, F-1)
-- -----------------------------------------------------------------------------------------------

-- Nameservers, search domains and ndots of /etc/resolv.conf.
local resolv_conf

local function read_resolv_conf()
    if resolv_conf then
        return resolv_conf
    end
    local rc = { nameservers = {}, search = {}, ndots = 1 }
    local f = io.open("/etc/resolv.conf", "r")
    if f then
        for line in f:lines() do
            local ns = line:match("^%s*nameserver%s+([^%s#;]+)")
            if ns then
                rc.nameservers[#rc.nameservers + 1] = ns
            end
            local search = line:match("^%s*search%s+(.+)$") or line:match("^%s*domain%s+(.+)$")
            if search then
                rc.search = {}
                for d in search:gmatch("[^%s#;]+") do
                    rc.search[#rc.search + 1] = d
                end
            end
            local nd = line:match("^%s*options%s.*ndots:(%d+)")
            if nd then
                rc.ndots = tonumber(nd)
            end
        end
        f:close()
    end
    resolv_conf = rc
    return rc
end


-- The nameservers APISIX uses (config.yaml dns_resolver or resolv.conf), else resolv.conf.
local function nameservers()
    local ok, utils = pcall(require, "apisix.core.utils")
    local list
    if ok and type(utils) == "table" and utils.get_resolver then
        list = utils.get_resolver()
    end
    if type(list) ~= "table" or #list == 0 then
        list = read_resolv_conf().nameservers
    end
    -- resty.dns.resolver wants "ip" or {ip, port}.
    local out = {}
    for _, ns in ipairs(list) do
        if type(ns) == "string" then
            local ip, port = ns:match("^%[(.+)%]:(%d+)$")
            if not ip then
                ip, port = ns:match("^([^:]+):(%d+)$")
            end
            if ip then
                out[#out + 1] = { ip, tonumber(port) }
            else
                out[#out + 1] = (ns:gsub("^%[(.*)%]$", "%1"))
            end
        elseif type(ns) == "table" then
            out[#out + 1] = ns
        end
    end
    return out
end


-- A and AAAA answers of one name. Returns the addresses, or nil and an error. NXDOMAIN and an
-- empty answer give an empty list with err "not found".
local function query_name(r, name)
    local addrs = {}
    local found = false
    for _, qtype in ipairs({ r.TYPE_A, r.TYPE_AAAA }) do
        local answers, err = r:query(name, { qtype = qtype }, {})
        if not answers then
            return nil, err
        end
        if answers.errcode and answers.errcode ~= 3 then
            return nil, "DNS error " .. answers.errcode .. " " .. tostring(answers.errstr)
        end
        for _, a in ipairs(answers) do
            if a.address and (a.type == r.TYPE_A or a.type == r.TYPE_AAAA) then
                addrs[#addrs + 1] = a.address
                found = true
            end
        end
    end
    return addrs, not found and "not found" or nil
end


-- Resolves a notification target host. The broker resolves names with the search domains of
-- its resolv.conf first (fewer dots than ndots), so the addresses of these names count too.
-- The name itself must resolve; else the target is rejected (fail closed).
local function resolve_host(conf, host)
    local resolver = require("resty.dns.resolver")
    local servers = nameservers()
    if not servers or #servers == 0 then
        return nil, "no nameserver"
    end
    local r, err = resolver:new({
        nameservers = servers,
        retrans = 2,
        timeout = math.min(conf.timeout_ms or 10000, 2000),
    })
    if not r then
        return nil, err
    end
    local addrs, qerr = query_name(r, host)
    if not addrs then
        return nil, qerr
    end
    if #addrs == 0 then
        return nil, qerr
    end
    local rc = read_resolv_conf()
    local _, dots = host:gsub("%.", "")
    if dots < rc.ndots then
        for _, d in ipairs(rc.search) do
            local more, merr = query_name(r, host .. "." .. d)
            if not more then
                return nil, merr
            end
            for _, a in ipairs(more) do
                addrs[#addrs + 1] = a
            end
        end
    end
    return addrs
end


-- G-8: answers are cached per worker for 60 s, keyed by host. Only answers are cached (also
-- "not found"); a timeout or another error is asked again next time.
local DNS_CACHE_TTL = 60
local dns_cache = lrucache.new(1000)

local function resolve_host_cached(conf, host)
    local hit = dns_cache:get(host)
    if hit then
        return hit.addrs, hit.err
    end
    local addrs, err = resolve_host(conf, host)
    if addrs or err == "not found" then
        dns_cache:set(host, { addrs = addrs, err = err }, DNS_CACHE_TTL)
    end
    return addrs, err
end


-- The resolve function for rules.prepare_subscription, or nil when resolve_targets is off.
-- The rules get it as a parameter, so the unit tests use fake answers.
local function resolver_factory(conf)
    if conf.resolve_targets == false then
        return nil
    end
    return function(host)
        local addrs, err = resolve_host_cached(conf, host)
        if not addrs and err then
            core.log.warn("ngsi-ld-guard: notification target not resolved: ", err)
        end
        return addrs, err
    end
end


-- -----------------------------------------------------------------------------------------------
-- Handlers (one per kind of request, see rules.classify)
-- -----------------------------------------------------------------------------------------------

local handlers = {}

local function check_path_id(conf, ctx, id)
    if not rules.has_dataset_prefix(id, conf.dataset_id) then
        return deny(conf, ctx, 404, "the entity is not in this dataset")
    end
end


function handlers.query_entities(conf, ctx, idx, route, args)
    local scoped, st, reason = rules.scope_query_args(args, conf.dataset_id)
    if not scoped then
        return deny(conf, ctx, st, reason)
    end
    return forward_filtered(conf, ctx, "entities", scoped)
end


function handlers.retrieve_entity(conf, ctx, idx, route, args)
    if not rules.has_dataset_prefix(route.id, conf.dataset_id) then
        return check_path_id(conf, ctx, route.id)
    end
    return forward_filtered(conf, ctx, "entities", args)
end


-- Requests on /entities/{id}/attrs[/{attr}].
local ATTRS_KINDS = { append_attrs = true, update_attrs = true, patch_attr = true,
                      replace_attr = true, delete_attr = true }

local function write_entity(mode, conf, ctx, idx, route, args)
    if route.id and not rules.has_dataset_prefix(route.id, conf.dataset_id) then
        return check_path_id(conf, ctx, route.id)
    end
    local data, raw, reason, err_type = read_body(conf, ctx)
    if data == nil then
        return deny(conf, ctx, raw, reason, err_type)
    end
    local ok, st
    if route.attr then
        ok, st, reason = rules.validate_attribute_fragment(route.attr, data, idx, {
            id = route.id,
            partial = mode == "partial",
            validator = validator,
        })
    else
        ok, st, reason = rules.validate_entity(data, idx, {
            mode = mode,
            path_id = route.id,
            key_values = rules.is_key_values(args),
            validator = validator,
        })
    end
    if not ok then
        return deny(conf, ctx, st, reason)
    end
    -- E4 (AC-43): without @context and without Link header the entity gets the context of
    -- its type, else the broker uses the default vocabulary. On /attrs[/{attr}] it goes into
    -- the Link header (type from the ID).
    if not ctx.ngsi_guard.has_link and ATTRS_KINDS[route.kind] then
        if data["@context"] == nil then
            local link
            link, st, reason = rules.default_context_link(idx, route.id)
            if not link then
                return deny(conf, ctx, st, reason)
            end
            core.request.set_header(ctx, "Link", link)
        end
    elseif not ctx.ngsi_guard.has_link then
        local added
        added, st, reason = rules.add_default_context(data, idx, route.id, route.attr ~= nil)
        if added == nil then
            return deny(conf, ctx, st, reason)
        end
        if added then
            raw = cjson.encode(data)
            core.request.set_header(ctx, "Content-Type", "application/ld+json")
        end
    end
    if rules.internal_contexts(data, idx) then
        raw = cjson.encode(data)
    end
    set_body(raw)
    set_args(ctx, args)
end


function handlers.create_entity(...)  return write_entity("create", ...) end
function handlers.replace_entity(...) return write_entity("replace", ...) end
function handlers.merge_entity(...)   return write_entity("partial", ...) end
function handlers.append_attrs(...)   return write_entity("partial", ...) end
function handlers.update_attrs(...)   return write_entity("partial", ...) end
function handlers.patch_attr(...)     return write_entity("partial", ...) end
function handlers.replace_attr(...)   return write_entity("replace", ...) end


function handlers.delete_entity(conf, ctx, idx, route, args)
    if not rules.has_dataset_prefix(route.id, conf.dataset_id) then
        return check_path_id(conf, ctx, route.id)
    end
    set_args(ctx, args)
end


-- DELETE /entities/{id}/attrs/{attr}: without a Link header the context of the type in the ID.
function handlers.delete_attr(conf, ctx, idx, route, args)
    if not rules.has_dataset_prefix(route.id, conf.dataset_id) then
        return check_path_id(conf, ctx, route.id)
    end
    if not ctx.ngsi_guard.has_link then
        local link, st, reason = rules.default_context_link(idx, route.id)
        if not link then
            return deny(conf, ctx, st, reason)
        end
        core.request.set_header(ctx, "Link", link)
    end
    set_args(ctx, args)
end


function handlers.batch(conf, ctx, idx, route, args)
    local data, raw, reason, err_type = read_body(conf, ctx)
    if data == nil then
        return deny(conf, ctx, raw, reason, err_type)
    end
    if not rules.is_array(data) or #data == 0 then
        return deny(conf, ctx, 400, "a batch must be a non-empty JSON array")
    end
    if #data > conf.max_batch_entities then
        return deny(conf, ctx, 400, "a batch must not have more than "
            .. conf.max_batch_entities .. " entries")
    end
    local valid, valid_ids, errors, added = rules.split_batch(route.op, data, idx, {
        key_values = rules.is_key_values(args),
        update_only = rules.has_option(args, "update"),
        validator = validator,
        add_context = not ctx.ngsi_guard.has_link,
    })
    local content_type = core.request.header(ctx, "Content-Type") or "application/json"
    if added then
        content_type = "application/ld+json"
    end
    if #errors == 0 then
        if added then
            core.request.set_header(ctx, "Content-Type", content_type)
        end
        if rules.internal_contexts(data, idx) or added then
            raw = cjson.encode(data)
        end
        set_body(raw)
        set_args(ctx, args)
        return
    end
    for _, e in ipairs(errors) do
        core.log.warn(core.json.encode({
            decision = "deny", plugin = plugin_name, dataset_id = conf.dataset_id,
            sub = ctx.ngsi_guard.sub or "anonymous", method = "POST", path = ctx.var.uri,
            reason = "batch entry rejected: " .. (e.error.detail or ""),
        }))
    end
    local status, body
    if #valid > 0 then
        rules.internal_contexts(valid, idx)
        local res, _, too_large = broker_request(conf, ctx, "POST",
            "entityOperations/" .. route.op, args, cjson.encode(valid),
            { ["Content-Type"] = content_type })
        if res then
            status = res.status
            body = res.body and res.body ~= "" and cjson.decode(res.body) or nil
        elseif too_large then
            return deny_broker(conf, ctx, true)
        else
            status = 503
        end
    end
    local st, merged = rules.merge_batch_result(valid_ids, status, body, errors)
    return own_response(conf, ctx, st, merged)
end


function handlers.query_post(conf, ctx, idx, route, args)
    local data, raw, reason, err_type = read_body(conf, ctx)
    if data == nil then
        return deny(conf, ctx, raw, reason, err_type)
    end
    local body, st
    body, st, reason = rules.scope_query_body(data, idx)
    if not body then
        return deny(conf, ctx, st, reason)
    end
    local ok
    ok, st, reason = rules.check_pick_join(args, body)
    if not ok then
        return deny(conf, ctx, st, reason)
    end
    rules.internal_contexts(body, idx)
    local encoded = cjson.encode(body)
    if not encoded then
        return deny(conf, ctx, 400, "the query cannot be encoded")
    end
    return forward_filtered(conf, ctx, "entities", args, encoded)
end


local function temporal_common(conf, ctx, method)
    if not conf.history_enabled then
        return deny(conf, ctx, 503, "the history is not available for this dataset")
    end
    if ngx.req.get_method() ~= (method or "GET") then
        return deny(conf, ctx, 405, "the temporal API is read-only")
    end
end


function handlers.temporal_query(conf, ctx, idx, route, args)
    local done = temporal_common(conf, ctx)
    if done then
        return done
    end
    return handlers.query_entities(conf, ctx, idx, route, args)
end


-- POST /temporal/entityOperations/query (E8): a read, same rules as /entityOperations/query.
function handlers.temporal_query_post(conf, ctx, idx, route, args)
    local done = temporal_common(conf, ctx, "POST")
    if done then
        return done
    end
    return handlers.query_post(conf, ctx, idx, route, args)
end


function handlers.temporal_entity(conf, ctx, idx, route, args)
    local done = temporal_common(conf, ctx)
    if done then
        return done
    end
    return handlers.retrieve_entity(conf, ctx, idx, route, args)
end


-- Number of entities of the Dataset of one type (and with one attribute).
local function count_entities(conf, ctx, idx, type_name, attr)
    local t = idx.types[type_name]
    local res, _, too_large = broker_request(conf, ctx, "GET", "entities", {
        type = type_name,
        idPattern = rules.default_id_pattern(conf.dataset_id),
        q = attr,
        count = "true",
        -- Scorpio 6.0.1 answers NGSILD-Results-Count: 0 for limit=0; limit=1 gives the real count.
        limit = "1",
    }, nil, { ["Link"] = rules.link_value(rules.to_internal(idx, t.context_url)) })
    if not res or res.status ~= 200 then
        return nil, too_large
    end
    return tonumber(res.headers["NGSILD-Results-Count"]) or 0
end


local function count_types(conf, ctx, idx, only)
    local counts = {}
    for _, tn in ipairs(idx.type_names) do
        if not only or only == tn then
            local n, too_large = count_entities(conf, ctx, idx, tn)
            if not n then
                return nil, too_large
            end
            counts[tn] = n
        end
    end
    return counts
end


function handlers.types(conf, ctx, idx, route, args)
    if route.name and not idx.types[route.name] then
        return deny(conf, ctx, 404, "the entity type is not in this dataset")
    end
    local counts, too_large = count_types(conf, ctx, idx, route.name)
    if not counts then
        return deny_broker(conf, ctx, too_large)
    end
    local body
    if route.name then
        body = rules.entity_type_info(idx, counts, route.name)
        if not body then
            return deny(conf, ctx, 404, "the entity type has no entities in this dataset")
        end
    elseif args.details == "true" then
        body = rules.entity_types_details(idx, counts)
    else
        body = rules.entity_type_list(idx, counts)
    end
    return own_response(conf, ctx, 200, body)
end


function handlers.attributes(conf, ctx, idx, route, args)
    if route.name and not idx.attrs[route.name] then
        return deny(conf, ctx, 404, "the attribute is not in this dataset")
    end
    local counts, too_large = count_types(conf, ctx, idx)
    if not counts then
        return deny_broker(conf, ctx, too_large)
    end
    if not route.name and args.details ~= "true" then
        return own_response(conf, ctx, 200, rules.attribute_list(idx, counts))
    end
    local attr_counts = {}
    for _, tn in ipairs(rules.types_with_entities(idx, counts)) do
        attr_counts[tn] = {}
        for name in pairs(idx.types[tn].attributes) do
            if not route.name or route.name == name then
                local n
                n, too_large = count_entities(conf, ctx, idx, tn, name)
                if not n then
                    return deny_broker(conf, ctx, too_large)
                end
                attr_counts[tn][name] = n
            end
        end
    end
    if route.name then
        local body = rules.attribute_info(idx, counts, attr_counts, route.name)
        if not body then
            return deny(conf, ctx, 404, "the attribute has no entities in this dataset")
        end
        return own_response(conf, ctx, 200, body)
    end
    return own_response(conf, ctx, 200, rules.attributes_details(idx, counts, attr_counts))
end


local function owner_of(ctx)
    local sub = ctx.ngsi_guard.sub
    if not sub then
        return "anonymous", true
    end
    return sub, false
end


-- Reads the subscriptions of the broker tenant page by page and calls on_page(page) for each
-- page. When on_page returns true, the reading stops. Returns true, or nil, status, reason.
local function each_subscription_page(conf, ctx, on_page)
    local offset = 0
    for _ = 1, 100 do
        local res, _, too_large = broker_request(conf, ctx, "GET", "subscriptions",
            { limit = "1000", offset = tostring(offset) })
        if too_large then
            return nil, 502, "the broker response is larger than max_response_bytes"
        end
        if not res or res.status ~= 200 then
            return nil, 503, "the broker is not available"
        end
        local page = cjson.decode(res.body)
        if type(page) ~= "table" then
            return nil, 502, "the broker sent an invalid subscription list"
        end
        if on_page(page) or #page < 1000 then
            break
        end
        offset = offset + 1000
    end
    return true
end


-- All subscriptions of the broker tenant. Returns the list, or nil, status, reason.
local function fetch_all_subscriptions(conf, ctx)
    local all = {}
    local ok, st, reason = each_subscription_page(conf, ctx, function(page)
        for _, s in ipairs(page) do
            all[#all + 1] = s
        end
    end)
    if not ok then
        return nil, st, reason
    end
    return all
end


-- R-43 (AC-55): with "Enable subscriptions" off, create and PATCH are rejected.
local function deny_subscriptions_off(conf, ctx)
    return deny(conf, ctx, 403, "subscriptions are not enabled for this API")
end


-- Q23 (V-1): the broker gets the context of the subscription only in the Link header, as the
-- internal URL (no @context in the body, so no JSON-LD body). jsonldContext in the body is the
-- public URL that the broker announces in notifications.
local function set_subscription_context(ctx, link_url)
    core.request.set_header(ctx, "Link", link_url and rules.link_value(link_url) or nil)
    core.request.set_header(ctx, "Content-Type", "application/json")
end


function handlers.create_subscription(conf, ctx, idx, route, args)
    if not conf.subscriptions_enabled then
        return deny_subscriptions_off(conf, ctx)
    end
    local owner, anonymous = owner_of(ctx)
    if not rules.valid_owner(owner, anonymous) then
        return deny(conf, ctx, 403, "the user ID cannot be used in a subscription ID")
    end
    local data, raw, reason, err_type = read_body(conf, ctx)
    if data == nil then
        return deny(conf, ctx, raw, reason, err_type)
    end
    local body, st
    body, st, reason = rules.prepare_subscription(data, idx, {
        mode = "create",
        owner = owner,
        anonymous = anonymous,
        local_id = require("resty.jit-uuid").generate_v4(),
        now = ngx.time(),
        max_lifetime = conf.anonymous_max_lifetime_seconds,
        allowlist = conf.notification_allowlist,
        resolve = resolver_factory(conf),
    })
    if not body then
        return deny(conf, ctx, st, reason)
    end
    -- Q18 (AC-44): anonymous subscriptions are limited in time only (max_lifetime above), not
    -- in number. Thus no count of the broker list and no lock (no shared dict).
    local link_url
    link_url, st, reason = rules.subscription_context(body, idx, ctx.ngsi_guard.link_url,
        ctx.ngsi_guard.slug, "create")
    if link_url == nil then
        return deny(conf, ctx, st, reason)
    end
    set_subscription_context(ctx, link_url)
    local encoded = cjson.encode(body)
    if not encoded then
        return deny(conf, ctx, 400, "the subscription cannot be encoded")
    end
    set_body(encoded)
    set_args(ctx, args)
end


function handlers.list_subscriptions(conf, ctx, idx, route, args)
    local owner, anonymous = owner_of(ctx)
    if anonymous then
        return deny(conf, ctx, 403, "anonymous clients cannot list subscriptions")
    end
    local manager = is_manager(conf, ctx)
    if not manager and not rules.valid_owner(owner, false) then
        return deny(conf, ctx, 403, "the user ID cannot be used in a subscription ID")
    end
    local all, st, reason = fetch_all_subscriptions(conf, ctx)
    if not all then
        return deny(conf, ctx, st, reason)
    end
    local filtered = rules.filter_subscriptions(all, conf.dataset_id, not manager and owner or nil)
    local page, total_or_status, reason = rules.paginate(filtered, args, 1000)
    if not page then
        return deny(conf, ctx, total_or_status, reason)
    end
    local headers
    if args.count == "true" then
        headers = { ["NGSILD-Results-Count"] = tostring(total_or_status) }
    end
    return own_response(conf, ctx, 200, page, headers)
end


function handlers.subscription(conf, ctx, idx, route, args)
    local owner, anonymous = owner_of(ctx)
    if anonymous then
        return deny(conf, ctx, 403, "anonymous clients can only create subscriptions")
    end
    local access = rules.subscription_access(route.id, conf.dataset_id,
        rules.valid_owner(owner, false) and owner or nil)
    if not access then
        return deny(conf, ctx, 404, "the subscription is not in this dataset")
    end
    if access == "foreign" and not is_manager(conf, ctx) then
        return deny(conf, ctx, 404, "the subscription belongs to another client")
    end
    local patch
    if ngx.req.get_method() == "PATCH" then
        if not conf.subscriptions_enabled then
            return deny_subscriptions_off(conf, ctx)
        end
        local data, raw, reason, err_type = read_body(conf, ctx)
        if data == nil then
            return deny(conf, ctx, raw, reason, err_type)
        end
        local body, st
        body, st, reason = rules.prepare_subscription(data, idx, {
            mode = "patch",
            owner = owner,
            path_id = route.id,
            allowlist = conf.notification_allowlist,
            resolve = resolver_factory(conf),
        })
        if not body then
            return deny(conf, ctx, st, reason)
        end
        local g = ctx.ngsi_guard
        -- E7: a client PATCH of isActive removes the platform pause marker. A client
        -- notification replaces the stored one (it cannot carry the marker); without one the
        -- plugin sends the stored notification without the marker.
        -- Q23: the broker replaces the stored compaction context with the context of every
        -- PATCH, so a PATCH without a context gets the one of the stored jsonldContext, and the
        -- stored entity selectors must fit a new context.
        local need_marker = body.isActive ~= nil and body.notification == nil
        local need_stored = need_marker or body.entities == nil
            or (body.jsonldContext == nil and body["@context"] == nil and not g.link_url)
        local stored
        if need_stored then
            local res, _, too_large = broker_request(conf, ctx, "GET",
                "subscriptions/" .. route.id, nil)
            if not res then
                return deny_broker(conf, ctx, too_large)
            end
            if res.status == 404 then
                return deny(conf, ctx, 404, "the subscription does not exist")
            end
            if res.status ~= 200 then
                return deny(conf, ctx, 502, "the broker did not return the subscription")
            end
            stored = cjson.decode(res.body)
            if type(stored) ~= "table" then
                return deny(conf, ctx, 502, "the broker sent an invalid subscription")
            end
        end
        if need_marker then
            body.notification = rules.notification_without_marker(stored)
        end
        local link_url
        link_url, st, reason = rules.subscription_context(body, idx, g.link_url, g.slug,
            "patch", stored)
        if link_url == nil then
            return deny(conf, ctx, st, reason)
        end
        set_subscription_context(ctx, link_url)
        patch = cjson.encode(body)
        if not patch then
            return deny(conf, ctx, 400, "the subscription cannot be encoded")
        end
    end
    return forward_filtered(conf, ctx, "subscription", args, patch)
end


-- D1 (AC-3, AC-12): GET jsonldContexts/{id} serves the @context of an entity type of the
-- Dataset; the ID is <URN of the Data structure version>:<entity type> (V-2). OPA has checked
-- READ on the Dataset (anonymous only on open data). Any other ID is 404. The document comes from the internal endpoint and holds no internal URL (D2).
local CONTEXT_MAX_AGE = "private, max-age=86400"

function handlers.serve_context(conf, ctx, idx, route, args)
    local url = rules.context_of(idx, route.id)
    if not url then
        return deny(conf, ctx, 404, "the @context is not a context of this dataset")
    end
    local res, err, too_large = http_call(conf, url, {
        method = "GET",
        headers = { ["Accept"] = "application/ld+json, application/json" },
    })
    if not res then
        core.log.error("ngsi-ld-guard: @context request failed: ", err)
        if too_large then
            return deny(conf, ctx, 502, "the @context is larger than max_response_bytes",
                "InternalError")
        end
        return deny(conf, ctx, 503, "the @context service is not available")
    end
    if res.status == 404 then
        return deny(conf, ctx, 404, "the @context is not available")
    end
    if res.status ~= 200 then
        return deny(conf, ctx, 502, "the @context could not be loaded", "InternalError")
    end
    ctx.ngsi_guard.own_response = true
    core.response.set_header("Content-Type", "application/ld+json")
    core.response.set_header("Cache-Control", CONTEXT_MAX_AGE)
    return core.response.exit(200, res.body)
end


-- -----------------------------------------------------------------------------------------------
-- Phases
-- -----------------------------------------------------------------------------------------------

local CREDENTIAL_HEADERS = { "Authorization", "Cookie", "X-Userinfo", "X-Access-Token",
                             "X-Id-Token" }

function _M.access(conf, ctx)
    local idx = get_index(conf)
    local g = {}
    ctx.ngsi_guard = g

    -- A client must not select a broker tenant. Compressed responses cannot be filtered.
    core.request.set_header(ctx, "NGSILD-Tenant", nil)
    core.request.set_header(ctx, "Accept-Encoding", nil)

    local p, st, reason = rules.parse_path(ctx.var.uri, conf.dataset_id)
    if not p then
        return deny(conf, ctx, st, reason)
    end
    g.slug = p.slug
    g.segs = p.segs
    g.sub = get_sub(ctx)

    local route
    route, st, reason = rules.classify(ngx.req.get_method(), p.segs)
    if not route then
        return deny(conf, ctx, st, reason)
    end
    g.route = route

    local length = tonumber(ctx.var.http_content_length)
    if length and length > conf.max_body_bytes then
        return deny(conf, ctx, 413, "the request body is too large")
    end

    local link = core.request.headers(ctx)["Link"]
    if link then
        local value
        value, st, reason = rules.check_link_header(link, idx)
        if value == nil then
            return deny(conf, ctx, st, reason)
        end
        core.request.set_header(ctx, "Link", value or nil)
        g.has_link = value and true or false
        -- The internal context URL of the Link header (Q23, subscriptions).
        g.link_url = value and value:match("^<([^>]*)>") or nil
    end

    local args
    args, st, reason = rules.check_common_args(core.request.get_uri_args(ctx),
        conf.max_join_level)
    if not args then
        return deny(conf, ctx, st, reason)
    end
    g.joined, g.inline = rules.join_mode(args)

    local code, body = handlers[route.kind](conf, ctx, idx, route, args)
    -- H-7: credentials of the client never go to the broker. Removed after the handler, because
    -- the second OPA call (is_manager) sends the request headers like the opa plugin does.
    for _, h in ipairs(CREDENTIAL_HEADERS) do
        core.request.set_header(ctx, h, nil)
    end
    return code, body
end


function _M.header_filter(conf, ctx)
    local g = ctx.ngsi_guard
    if not g or g.own_response then
        return
    end
    local link = ngx.header["Link"]
    if link ~= nil then
        link = rules.strip_paging_links(link)       -- H-4
    end
    if type(link) == "string" then
        ngx.header["Link"] = to_public(conf, ctx, link)
    elseif type(link) == "table" then
        local out = {}
        for i, v in ipairs(link) do
            out[i] = to_public(conf, ctx, v)
        end
        ngx.header["Link"] = out
    elseif ngx.header["Link"] ~= nil then
        ngx.header["Link"] = nil
    end
    local location = ngx.header["Location"]
    if type(location) == "string" and g.slug then
        local rest = location:match("^/ngsi%-ld/v1/(.*)$")
        if not rest and rules.starts_with(location, conf.broker_url .. "/ngsi-ld/v1/") then
            rest = location:sub(#conf.broker_url + #"/ngsi-ld/v1/" + 1)
        end
        if rest then
            ngx.header["Location"] = "/v1/datasets/" .. conf.dataset_id .. "/" .. g.slug
                .. "/ngsi-ld/v1/" .. rest
        end
    end
    local content_type = ngx.header["Content-Type"]
    if type(content_type) == "string" and content_type:find("json", 1, true) then
        g.rewrite_body = true
        core.response.clear_header_as_body_modified()
    end
end


function _M.body_filter(conf, ctx)
    local g = ctx.ngsi_guard
    if not g or not g.rewrite_body then
        return
    end
    -- Only the context URLs are rewritten here. Responses that must be filtered do not come
    -- this way (forward_filtered, G-2).
    local body = core.response.hold_body_chunk(ctx)
    if not body then
        return
    end
    ngx.arg[1] = to_public(conf, ctx, body)
end


return _M
