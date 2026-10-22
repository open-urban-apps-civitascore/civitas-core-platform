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

-- ngsi-ld-guard: the Policy Enforcement Point of an NGSI-LD named API route.
--
-- All Datasets share one tenant of the NGSI-LD broker (Scorpio). The boundary is the Dataset in
-- the entity ID (urn:ngsi-ld:<datasetId>:...) and in the subscription ID. The `opa` plugin decides
-- the Permission before this plugin runs (priority 2001). This plugin parses and normalizes the
-- request, checks its form and its values, and sends the facts with the route configuration to
-- OPA (policy civitas/ngsild/decision, contract C11). OPA decides the boundary, the closed world,
-- the switches and the rules of subscriptions (spec epic-295 lean, 11.0, 11.4, D10). The plugin
-- enforces the decision: it answers, rewrites and filters. It fails closed when OPA cannot be
-- asked (503).
--
-- The parsing, the facts and the rewrites are in apisix/plugins/ngsi-ld-guard/rules.lua. This
-- file does the I/O.

local core   = require("apisix.core")
local http   = require("resty.http")
local lrucache = require("resty.lrucache")
local rules  = require("apisix.plugins.ngsi-ld-guard.rules")

local ngx      = ngx
local type     = type
local pairs    = pairs
local ipairs   = ipairs
local tonumber = tonumber
local tostring = tostring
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
        -- Internal base of the @context documents: the folder of the Dataset on the read listener of
        -- the context backend, <read base>/<dataset ID>; a document is <base>/<URN>:<entity type>.
        -- Only Scorpio, NiFi and this plugin load them; APISIX does not route to it (D11, D16).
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
        -- D-e (R-42): the history is on by default, as the Helm value of the broker.
        history_enabled = { type = "boolean", default = true },
        -- D10 (C11): OPA decides the rules of this plugin.
        opa_url = { type = "string", pattern = "^https?://" },
        opa_policy = { type = "string", default = "civitas/ngsild/decision" },
        max_body_bytes = { type = "integer", minimum = 1, default = 1048576 },
        max_batch_entities = { type = "integer", minimum = 1, default = 1000 },
        max_response_bytes = { type = "integer", minimum = 1, default = 10485760 },
        -- R-14: broker count queries of one /types or /attributes request (details=true).
        max_count_queries = { type = "integer", minimum = 1, default = 100 },
        timeout_ms = { type = "integer", minimum = 1, default = 10000 },
        resolve_targets = { type = "boolean", default = true },
        -- R-43 (AC-55, AC-56): "Enable subscriptions" of this named API. Off: no create, no
        -- change of subscriptions; reading and deleting stay possible.
        subscriptions_enabled = { type = "boolean", default = false },
        -- R-41 (AC-50, AC-51): "Enable data writes" of this named API. Off: OPA rejects every
        -- write (403); reads stay possible.
        writes_enabled = { type = "boolean", default = false },
    },
    required = { "dataset_id", "broker_url", "entity_types", "opa_url" },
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

-- Title of a 502 of serve_context: the default title of 502 is about a broker response (K-3).
local CONTEXT_ERROR_TITLE = "@context not available"

-- The answer to a rejected request. The OPA decision log records the decisions (ADR 032); the
-- plugin logs only technical errors, never the user ID or query values (D10, R-21).
local function deny(conf, ctx, status, reason, err_type, title)
    local g = ctx.ngsi_guard or {}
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


-- -----------------------------------------------------------------------------------------------
-- Decision (OPA, D10, contract C11)
-- -----------------------------------------------------------------------------------------------

-- The configuration in the OPA input: C3 without the broker URL, the OPA settings and the value
-- schemas (OPA does not need them). Built once per configuration object.
local OPA_CONFIG_SKIP = { broker_url = true, opa_url = true, opa_policy = true,
                          entity_types = true }
local opa_config_cache = setmetatable({}, { __mode = "k" })

local function opa_config(conf)
    local c = opa_config_cache[conf]
    if c then
        return c
    end
    c = {}
    for k, v in pairs(conf) do
        if not OPA_CONFIG_SKIP[k] then
            c[k] = v
        end
    end
    local types = rules.new_array()
    for i, et in ipairs(conf.entity_types or {}) do
        types[i] = { type = et.type, context_url = et.context_url, attributes = et.attributes }
    end
    c.entity_types = types
    local allowlist = rules.new_array()
    for i, e in ipairs(conf.notification_allowlist or {}) do
        allowlist[i] = e
    end
    c.notification_allowlist = allowlist
    opa_config_cache[conf] = c
    return c
end


-- Asks OPA (policy conf.opa_policy) for the decision on the facts of the request, and on the
-- facts of a broker response (`response`, second call). Only the identity header of the client
-- goes to OPA; the path is the normalized path, without the query. Returns the decision, or nil
-- when OPA cannot be asked (the caller fails closed).
local function decide(conf, ctx, facts, response)
    if not conf.opa_url then
        core.log.error("ngsi-ld-guard: opa_url is not configured")
        return nil
    end
    local headers = {}
    local userinfo = core.request.header(ctx, "X-Userinfo")
    if userinfo then
        headers["X-Userinfo"] = userinfo
    end
    local body = cjson.encode({ input = {
        request = { method = ngx.req.get_method(), path = ctx.var.uri, headers = headers },
        ngsild = { config = opa_config(conf), request = facts, response = response },
    } })
    if not body then
        core.log.error("ngsi-ld-guard: the OPA input cannot be encoded")
        return nil
    end
    local res, err = http_call(conf, conf.opa_url .. "/v1/data/" .. conf.opa_policy, {
        method = "POST",
        body = body,
        headers = { ["Content-Type"] = "application/json" },
    })
    if not res or res.status ~= 200 then
        core.log.error("ngsi-ld-guard: OPA decision failed: ", err or res.status)
        return nil
    end
    local data = cjson.decode(res.body)
    local d = type(data) == "table" and data.result
    if type(d) ~= "table" or type(d.allow) ~= "boolean" then
        core.log.error("ngsi-ld-guard: OPA sent no decision")
        return nil
    end
    return d
end


-- Adds the facts of the path and the common parameters, asks OPA and answers the request when
-- OPA denies it, or when OPA cannot be asked (503). Returns the decision when the request is
-- allowed, else nil and the answer.
local function authorize(conf, ctx, facts)
    local g = ctx.ngsi_guard
    facts.kind = g.route.kind
    facts.path_dataset = g.path_dataset
    facts.link_context = g.link_context
    facts.join_level = g.join_level
    g.facts = facts
    local d = decide(conf, ctx, facts)
    if not d then
        return nil, deny(conf, ctx, 503, "the authorization service is not available")
    end
    if d.allow ~= true then
        local status = tonumber(d.status) or 403
        return nil, deny(conf, ctx, status, type(d.reason) == "string" and d.reason or "denied")
    end
    g.decision = d
    return d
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
    local opts = { inline = g.inline, joined = g.joined, rels = get_index(conf).rels }
    if kind == "entities" then
        -- D10: OPA decides which entities of the answer the client gets (allowed_ids).
        local ids, why = rules.response_ids(res.status, res.headers["Content-Type"], res.body,
            opts, cjson)
        if not ids then
            return deny(conf, ctx, 502, why, "InternalError", "response could not be checked")
        end
        local allowed = {}
        if #ids > 0 then
            local d = decide(conf, ctx, g.facts, { ids = ids })
            if not d or d.allow ~= true then
                return deny(conf, ctx, 502, "the response could not be checked",
                    "InternalError", "response could not be checked")
            end
            allowed = d.allowed_ids
        end
        opts.own = rules.own_predicate(allowed)
    end
    local out, reason = rules.filter_response(kind, res.status, res.headers["Content-Type"],
        res.body, opts, cjson)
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


-- The A and AAAA answers for the host of a notification target, as facts for OPA (E2, F-1).
-- nil when the plugin does not resolve it: resolve_targets off, an IP literal, or a target that
-- OPA rejects anyway (rules.target_needs_lookup). OPA rejects a host name without addresses.
local function target_addresses(conf, parsed_target)
    if conf.resolve_targets == false
            or not rules.target_needs_lookup(parsed_target, conf.notification_allowlist) then
        return nil
    end
    local ok, addrs, err = pcall(resolve_host_cached, conf, parsed_target.host)
    if not ok then
        addrs, err = nil, addrs
    end
    if type(addrs) ~= "table" or #addrs == 0 then
        core.log.warn("ngsi-ld-guard: notification target not resolved: ", tostring(err))
        return rules.new_array()
    end
    local out = rules.new_array()
    for i, a in ipairs(addrs) do
        out[i] = a
    end
    return out
end


-- -----------------------------------------------------------------------------------------------
-- Handlers (one per kind of request, see rules.classify)
-- -----------------------------------------------------------------------------------------------

local handlers = {}

-- Every handler checks the form, collects the facts, asks OPA (authorize) and then forwards the
-- request with the rewrites of the decision. A handler returns the result of an answer.

function handlers.query_entities(conf, ctx, idx, route, args)
    local scope, st, reason = rules.query_scope(args)
    if not scope then
        return deny(conf, ctx, st, reason)
    end
    local d, s2, b2 = authorize(conf, ctx, { ids = scope.ids, id_patterns = scope.id_patterns })
    if not d then
        return s2, b2
    end
    local scoped
    scoped, st, reason = rules.scope_query_args(args, conf.dataset_id, scope)
    if not scoped then
        return deny(conf, ctx, st, reason)
    end
    return forward_filtered(conf, ctx, "entities", scoped)
end


function handlers.retrieve_entity(conf, ctx, idx, route, args)
    local d, st, body = authorize(conf, ctx, { path_id = route.id })
    if not d then
        return st, body
    end
    return forward_filtered(conf, ctx, "entities", args)
end


-- Requests on /entities/{id}/attrs[/{attr}].
local ATTRS_KINDS = { append_attrs = true, update_attrs = true, patch_attr = true,
                      replace_attr = true, delete_attr = true }

-- The @context URLs of a body must have an internal form after OPA allowed them (fail closed).
local function rewrite_contexts(conf, ctx, data, idx, urls)
    if not rules.contexts_mappable(urls, idx) then
        return nil, deny(conf, ctx, 400, "@context is not a context of this dataset")
    end
    return rules.internal_contexts(data, idx)
end


local function write_entity(mode, conf, ctx, idx, route, args)
    local data, raw, reason, err_type = read_body(conf, ctx)
    if data == nil then
        return deny(conf, ctx, raw, reason, err_type)
    end
    local fact, st
    if route.attr then
        fact, st, reason = rules.validate_attribute_fragment(route.attr, data, idx, {
            id = route.id,
            partial = mode == "partial",
            validator = validator,
        })
    else
        fact, st, reason = rules.validate_entity(data, idx, {
            mode = mode,
            path_id = route.id,
            key_values = rules.is_key_values(args),
            validator = validator,
        })
    end
    if not fact then
        return deny(conf, ctx, st, reason)
    end
    local entities = rules.new_array()
    entities[1] = fact
    local d, s2, b2 = authorize(conf, ctx, { path_id = route.id, entities = entities })
    if not d then
        return s2, b2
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
    local changed, s3, b3 = rewrite_contexts(conf, ctx, data, idx, fact.contexts)
    if changed == nil then
        return s3, b3
    end
    if changed then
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
    local d, st, body = authorize(conf, ctx, { path_id = route.id })
    if not d then
        return st, body
    end
    set_args(ctx, args)
end


-- DELETE /entities/{id}/attrs/{attr}: without a Link header the context of the type in the ID,
-- so OPA checks that type (entity fact with the ID of the path).
function handlers.delete_attr(conf, ctx, idx, route, args)
    local facts = { path_id = route.id }
    if not ctx.ngsi_guard.has_link then
        local entities = rules.new_array()
        entities[1] = { ref_id = route.id, attributes = rules.new_array(),
                        contexts = rules.new_array() }
        facts.entities = entities
    end
    local d, st, body = authorize(conf, ctx, facts)
    if not d then
        return st, body
    end
    if not ctx.ngsi_guard.has_link then
        local link, s2, reason = rules.default_context_link(idx, route.id)
        if not link then
            return deny(conf, ctx, s2, reason)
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
    local prepared = rules.batch_facts(route.op, data, idx, {
        key_values = rules.is_key_values(args),
        update_only = rules.has_option(args, "update"),
        validator = validator,
    })
    local d, s2, b2 = authorize(conf, ctx, { entities = rules.batch_entity_facts(prepared) })
    if not d then
        return s2, b2
    end
    local valid, valid_ids, errors, added = rules.batch_apply(prepared, d.entries, idx, {
        add_context = not ctx.ngsi_guard.has_link,
    })
    -- The @context URLs of the forwarded items must have an internal form (fail closed).
    for _, en in ipairs(prepared.entries) do
        if not rules.contexts_mappable(en.fact.contexts, idx) then
            return deny(conf, ctx, 400, "@context is not a context of this dataset")
        end
    end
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
    local facts, st
    facts, st, reason = rules.query_body_facts(data)
    if not facts then
        return deny(conf, ctx, st, reason)
    end
    local ok
    ok, st, reason = rules.check_pick_join(args, data)
    if not ok then
        return deny(conf, ctx, st, reason)
    end
    local d, s2, b2 = authorize(conf, ctx, { contexts = facts.contexts, ids = facts.ids,
                                             id_patterns = facts.id_patterns })
    if not d then
        return s2, b2
    end
    local body
    body, st, reason = rules.apply_query_body(data, idx, facts)
    if not body then
        return deny(conf, ctx, st, reason)
    end
    local changed, s3, b3 = rewrite_contexts(conf, ctx, body, idx, facts.contexts)
    if changed == nil then
        return s3, b3
    end
    local encoded = cjson.encode(body)
    if not encoded then
        return deny(conf, ctx, 400, "the query cannot be encoded")
    end
    return forward_filtered(conf, ctx, "entities", args, encoded)
end


-- The temporal paths have the same rules as the entity paths. OPA decides the history switch
-- and that the Temporal API is read-only (route kinds temporal_*).
function handlers.temporal_query(conf, ctx, idx, route, args)
    return handlers.query_entities(conf, ctx, idx, route, args)
end


-- POST /temporal/entityOperations/query (E8): a read, same rules as /entityOperations/query.
function handlers.temporal_query_post(conf, ctx, idx, route, args)
    return handlers.query_post(conf, ctx, idx, route, args)
end


function handlers.temporal_entity(conf, ctx, idx, route, args)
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
    local d, s2, b2 = authorize(conf, ctx, { type_name = route.name })
    if not d then
        return s2, b2
    end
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
    local d, s2, b2 = authorize(conf, ctx, { attribute_name = route.name })
    if not d then
        return s2, b2
    end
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
    -- R-14: one count query per type and attribute; at most max_count_queries for one request.
    local with_entities = rules.types_with_entities(idx, counts)
    local needed = 0
    for _, tn in ipairs(with_entities) do
        for name in pairs(idx.types[tn].attributes) do
            if not route.name or route.name == name then
                needed = needed + 1
            end
        end
    end
    if needed > (conf.max_count_queries or 100) then
        return deny(conf, ctx, 400, "the dataset has too many attributes for details=true; "
            .. "ask for one attribute with /attributes/{name}")
    end
    local attr_counts = {}
    for _, tn in ipairs(with_entities) do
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
-- page. When on_page returns true, the reading stops; when it returns false and a status, the
-- reading fails with it. Returns true, or nil, status, reason.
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
        local stop, st, reason = on_page(page)
        if stop == false and st then
            return nil, st, reason
        end
        if stop or #page < 1000 then
            break
        end
        offset = offset + 1000
    end
    return true
end


-- Q23 (V-1): the broker gets the context of the subscription only in the Link header, as the
-- internal URL (no @context in the body, so no JSON-LD body). jsonldContext in the body is the
-- public URL that the broker announces in notifications.
local function set_subscription_context(ctx, link_url)
    core.request.set_header(ctx, "Link", link_url and rules.link_value(link_url) or nil)
    core.request.set_header(ctx, "Content-Type", "application/json")
end


-- The facts of a subscription body for OPA (C11), from rules.prepare_subscription.
local function subscription_facts(conf, sub_facts, path_id)
    local subscription = {
        path_id = path_id,
        id = sub_facts.id,
        jsonld_context = sub_facts.jsonld_context,
        target = sub_facts.target,
        now = ngx.time(),
    }
    if sub_facts.parsed_target then
        subscription.addresses = target_addresses(conf, sub_facts.parsed_target)
    end
    return {
        contexts = sub_facts.contexts,
        ids = sub_facts.ids,
        id_patterns = sub_facts.id_patterns,
        subscription = subscription,
    }
end


-- The internal form of the context URL of the Link header (Q23), or nil.
local function internal_link_url(idx, g)
    return g.link_context and rules.to_internal(idx, g.link_context) or nil
end


function handlers.create_subscription(conf, ctx, idx, route, args)
    local owner = owner_of(ctx)
    local data, raw, reason, err_type = read_body(conf, ctx)
    if data == nil then
        return deny(conf, ctx, raw, reason, err_type)
    end
    local body, st
    body, st, reason = rules.prepare_subscription(data, idx, {
        mode = "create",
        owner = owner,
        local_id = require("resty.jit-uuid").generate_v4(),
    })
    if not body then
        return deny(conf, ctx, st, reason)
    end
    local sub_facts = st
    local d, s2, b2 = authorize(conf, ctx, subscription_facts(conf, sub_facts))
    if not d then
        return s2, b2
    end
    local ok
    ok, st, reason = rules.finish_subscription(body, idx, sub_facts, d)
    if not ok then
        return deny(conf, ctx, st, reason)
    end
    -- Q18 (AC-44): anonymous subscriptions are limited in time only (max_expires_at of OPA),
    -- not in number. Thus no count of the broker list and no lock (no shared dict).
    if not rules.contexts_mappable(sub_facts.contexts, idx) then
        return deny(conf, ctx, 400, "@context is not a context of this dataset")
    end
    local link_url
    link_url, st, reason = rules.subscription_context(body, idx, internal_link_url(idx, ctx.ngsi_guard),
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


-- OPA decides who may list (no anonymous client; an owner ID or the manager Permission) and,
-- page by page, which subscriptions the client sees (visible_subscriptions).
function handlers.list_subscriptions(conf, ctx, idx, route, args)
    local d, s2, b2 = authorize(conf, ctx, {})
    if not d then
        return s2, b2
    end
    local visible = rules.new_array()
    local ok, st, reason = each_subscription_page(conf, ctx, function(page)
        local ids = rules.subscription_ids(page)
        if #ids == 0 then
            return nil
        end
        local pd = decide(conf, ctx, ctx.ngsi_guard.facts, { subscription_ids = ids })
        if not pd or pd.allow ~= true then
            return false, 503, "the authorization service is not available"
        end
        rules.keep_subscriptions(page, pd.visible_subscriptions, visible)
        return nil
    end)
    if not ok then
        return deny(conf, ctx, st, reason)
    end
    local page, total_or_status
    page, total_or_status, reason = rules.paginate(visible, args, 1000)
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
    local owner = owner_of(ctx)
    local body, sub_facts
    if ngx.req.get_method() == "PATCH" then
        local data, raw, reason, err_type = read_body(conf, ctx)
        if data == nil then
            return deny(conf, ctx, raw, reason, err_type)
        end
        local st
        body, st, reason = rules.prepare_subscription(data, idx, {
            mode = "patch",
            owner = owner,
            path_id = route.id,
        })
        if not body then
            return deny(conf, ctx, st, reason)
        end
        sub_facts = st
    end
    local facts = sub_facts and subscription_facts(conf, sub_facts, route.id)
        or { subscription = { path_id = route.id } }
    local d, s2, b2 = authorize(conf, ctx, facts)
    if not d then
        return s2, b2
    end
    local patch
    if body then
        local ok, st, reason = rules.finish_subscription(body, idx, sub_facts, d)
        if not ok then
            return deny(conf, ctx, st, reason)
        end
        if not rules.contexts_mappable(sub_facts.contexts, idx) then
            return deny(conf, ctx, 400, "@context is not a context of this dataset")
        end
        local g = ctx.ngsi_guard
        local link_url = internal_link_url(idx, g)
        -- E7: a client PATCH of isActive removes the platform pause marker. A client
        -- notification replaces the stored one (it cannot carry the marker); without one the
        -- plugin sends the stored notification without the marker.
        -- Q23: the broker replaces the stored compaction context with the context of every
        -- PATCH, so a PATCH without a context gets the one of the stored jsonldContext, and the
        -- stored entity selectors must fit a new context.
        local need_marker = body.isActive ~= nil and body.notification == nil
        local need_stored = need_marker or body.entities == nil
            or (body.jsonldContext == nil and body["@context"] == nil and not link_url)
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
        local target
        target, st, reason = rules.subscription_context(body, idx, link_url, g.slug,
            "patch", stored)
        if target == nil then
            return deny(conf, ctx, st, reason)
        end
        set_subscription_context(ctx, target)
        patch = cjson.encode(body)
        if not patch then
            return deny(conf, ctx, 400, "the subscription cannot be encoded")
        end
    end
    return forward_filtered(conf, ctx, "subscription", args, patch)
end


-- D1 (AC-3, AC-12): GET jsonldContexts/{id} serves the @context of an entity type of the
-- Dataset; the ID is <URN of the Data structure version>:<entity type> (V-2). The `opa` plugin
-- has checked READ on the Dataset (anonymous only on open data); OPA decides that the ID is a
-- context of the Dataset (D10). The document comes from the read listener of the context
-- backend, <read base>/<dataset ID>/<context ID> (C3, C12, D16), and holds no internal URL (D2).
local CONTEXT_MAX_AGE = "private, max-age=86400"

function handlers.serve_context(conf, ctx, idx, route, args)
    local d, s2, b2 = authorize(conf, ctx, { context_id = route.id })
    if not d then
        return s2, b2
    end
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
                "InternalError", CONTEXT_ERROR_TITLE)
        end
        return deny(conf, ctx, 503, "the @context service is not available")
    end
    if res.status == 404 then
        -- D14: C3 names the ID, so the document must be in the folder of the Dataset. A
        -- missing document is a fault of the context backend (for example a lost volume), not
        -- of the client. Repair: unrelease and release the Dataset.
        core.log.error("ngsi-ld-guard: the context backend has no document for the @context ",
            route.id, " of dataset ", conf.dataset_id)
        return deny(conf, ctx, 502, "the @context could not be loaded", "InternalError",
            CONTEXT_ERROR_TITLE)
    end
    if res.status ~= 200 then
        return deny(conf, ctx, 502, "the @context could not be loaded", "InternalError",
            CONTEXT_ERROR_TITLE)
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

    local p, st, reason = rules.parse_path(ctx.var.uri)
    if not p then
        return deny(conf, ctx, st, reason)
    end
    g.path_dataset = p.dataset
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

    -- The context of the Link header: OPA decides it (link_context); the broker gets the internal
    -- form. Other link values are dropped.
    local link = core.request.headers(ctx)["Link"]
    if link then
        local url
        url, st, reason = rules.parse_link_header(link)
        if url == nil then
            return deny(conf, ctx, st, reason)
        end
        g.has_link = url and true or false
        g.link_context = url or nil
        if url and not rules.context_internal(idx, url) then
            -- Not a context of the Dataset: OPA rejects it; the header must not reach the broker.
            core.request.set_header(ctx, "Link", nil)
        else
            core.request.set_header(ctx, "Link",
                url and rules.link_value(rules.to_internal(idx, url)) or nil)
        end
    end

    local args, join_level
    args, join_level, reason = rules.check_common_args(core.request.get_uri_args(ctx))
    if not args then
        return deny(conf, ctx, join_level, reason)
    end
    g.join_level = join_level
    g.joined, g.inline = rules.join_mode(args)

    local code, body = handlers[route.kind](conf, ctx, idx, route, args)
    -- H-7: credentials of the client never go to the broker. Removed after the handler, because
    -- the OPA call (decide) sends the identity header (X-Userinfo) like the opa plugin does.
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
