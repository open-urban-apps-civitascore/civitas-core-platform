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
-- Each Dataset is one tenant of the NGSI-LD broker (Scorpio): the plugin sets the tenant header to
-- the Dataset of the route on every request, so a client never reaches another Dataset. The `opa`
-- plugin decides the Permission on the Dataset before this plugin runs (priority 2001), with the
-- switches of the named API. This plugin validates the input like a backend validates a body: the
-- form and the values, the entity types, attributes and @context documents of the Dataset, the
-- notification target against the allowlist of the API, the history switch (400, 403, 405, 503).
-- It asks OPA (policy civitas/ngsild/decision, contract C11) only who may use which subscription
-- (spec epic-295 lean, 11.0, 11.4, D10) and enforces that decision. It rewrites the @context URLs
-- between their public and their internal form. It fails closed when OPA cannot be asked or the
-- plugin metadata is missing (503).
--
-- The route configuration holds the facts of the Dataset; the settings of the gateway (broker, OPA,
-- history switch, limits) are the plugin metadata, which applies to every route.
--
-- The parsing, the facts and the rewrites are in apisix/plugins/ngsi-ld-guard/rules.lua. This
-- file does the I/O.

local core          = require("apisix.core")
local apisix_plugin = require("apisix.plugin")
local http          = require("resty.http")
local rules         = require("apisix.plugins.ngsi-ld-guard.rules")

local ngx      = ngx
local type     = type
local pairs    = pairs
local ipairs   = ipairs
local tonumber = tonumber
local tostring = tostring
local require  = require
local unpack   = unpack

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


-- The header that selects the broker tenant: the Dataset of the route.
local TENANT_HEADER = "NGSILD-Tenant"

-- The route configuration: the facts of one Dataset (contract C3). Unknown and missing keys are
-- rejected, so a renamed key fails when the route is written instead of taking a default.
local schema = {
    type = "object",
    properties = {
        dataset_id = {
            type = "string",
            pattern = "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$",
        },
        -- Public prefix of the Dataset: <api base>/v1/datasets/<dataset_id> (D1).
        context_public_base = { type = "string" },
        -- Internal base of the @context documents: the folder of the Dataset on the read listener of
        -- the context backend, <read base>/<dataset ID>; a document is <base>/<URN>:<entity type>.
        -- Only Scorpio, NiFi and this plugin load them; APISIX does not route to it (D11, D16).
        context_internal_base = { type = "string" },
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
                required = { "type", "context_url", "attributes", "value_schemas", "required" },
                additionalProperties = false,
            },
        },
        notification_allowlist = { type = "array", items = { type = "string" } },
    },
    required = { "dataset_id", "context_public_base", "context_internal_base", "entity_types",
                 "notification_allowlist" },
    additionalProperties = false,
}

-- The settings of the gateway, the same for every route: the plugin metadata, which the deployment
-- writes (Admin API, plugin_metadata/ngsi-ld-guard). A changed value applies to every route at
-- once, without a release of the Datasets. The values of the operator have no default.
local metadata_schema = {
    type = "object",
    properties = {
        -- APISIX stores the plugin name with the metadata.
        id = { type = "string" },
        broker_url = { type = "string", pattern = "^https?://[^/]+$" },
        -- D10 (C11): OPA decides who may use which subscription.
        opa_url = { type = "string", pattern = "^https?://" },
        opa_policy = { type = "string", default = "civitas/ngsild/decision" },
        -- The same value as the history switch of the broker (D-e).
        history_enabled = { type = "boolean" },
        anonymous_max_lifetime_seconds = { type = "integer", minimum = 1 },
        core_context = {
            type = "string",
            default = "https://uri.etsi.org/ngsi-ld/v1/ngsi-ld-core-context-v1.9.jsonld",
        },
        max_body_bytes = { type = "integer", minimum = 1, default = 1048576 },
        max_batch_entities = { type = "integer", minimum = 1, default = 1000 },
        -- The answers the plugin reads itself: subscriptions, @context documents.
        max_response_bytes = { type = "integer", minimum = 1, default = 10485760 },
        timeout_ms = { type = "integer", minimum = 1, default = 10000 },
    },
    required = { "broker_url", "opa_url", "history_enabled", "anonymous_max_lifetime_seconds" },
    additionalProperties = false,
}

local _M = {
    version = 0.1,
    priority = 1990,
    name = plugin_name,
    schema = schema,
    metadata_schema = metadata_schema,
}


function _M.check_schema(conf, schema_type)
    if schema_type == core.schema.TYPE_METADATA then
        return core.schema.check(metadata_schema, conf)
    end
    return core.schema.check(schema, conf)
end


-- The route configuration together with the plugin metadata, one table per route configuration
-- and metadata version. Nil when the metadata is missing.
local settings_cache = setmetatable({}, { __mode = "k" })

local function with_settings(route_conf)
    local metadata = apisix_plugin.plugin_metadata(plugin_name)
    local settings = metadata and metadata.value
    if type(settings) ~= "table" then
        return nil
    end
    local cached = settings_cache[route_conf]
    if cached and cached.settings == settings then
        return cached.conf
    end
    local conf = {}
    for k, v in pairs(settings) do
        conf[k] = v
    end
    conf.id = nil
    for k, v in pairs(route_conf) do
        conf[k] = v
    end
    settings_cache[route_conf] = { settings = settings, conf = conf }
    return conf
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


-- A call of the plugin to the broker, always in the tenant of the Dataset.
local function broker_request(conf, ctx, method, rest, query, body, extra_headers)
    local headers = {
        ["Accept"] = "application/json",
        [TENANT_HEADER] = conf.dataset_id,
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

-- The configuration in the OPA input: what the subscription rules read.
local function opa_config(conf)
    return {
        dataset_id = conf.dataset_id,
        anonymous_max_lifetime_seconds = conf.anonymous_max_lifetime_seconds,
    }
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


-- Asks OPA about a subscription request and answers the request when OPA denies it, or when OPA
-- cannot be asked (503). Returns the decision when the request is allowed, else nil and the
-- answer.
local function authorize(conf, ctx, facts)
    local g = ctx.ngsi_guard
    facts.kind = g.route.kind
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


-- -----------------------------------------------------------------------------------------------
-- Handlers (one per kind of request, see rules.classify)
-- -----------------------------------------------------------------------------------------------

local handlers = {}

-- Every handler validates the request and then lets APISIX forward it with the rewrites. The
-- subscription handlers also ask OPA (authorize). A handler that answers itself returns the
-- result of the answer.

-- Reads: the broker answers in the tenant of the Dataset.
function handlers.forward()
end

handlers.query_entities = handlers.forward
handlers.retrieve_entity = handlers.forward
handlers.delete_entity = handlers.forward
handlers.types = handlers.forward
handlers.attributes = handlers.forward
-- The temporal paths have the same rules as the entity paths; access checks the history switch
-- and that the Temporal API is read-only (rules.check_temporal).
handlers.temporal_query = handlers.forward
handlers.temporal_entity = handlers.forward


-- Requests on /entities/{id}/attrs[/{attr}].
local ATTRS_KINDS = { append_attrs = true, update_attrs = true, patch_attr = true,
                      replace_attr = true, delete_attr = true }

-- The @context URLs of a body must be contexts of the Dataset; they go to the broker in their
-- internal form.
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
    -- A fragment without type is validated against the types of its @context.
    local fact, st
    local link_url = ctx.ngsi_guard.link_context
    if route.attr then
        fact, st, reason = rules.validate_attribute_fragment(route.attr, data, idx, {
            partial = mode == "partial",
            validator = validator,
            link_url = link_url,
        })
    else
        fact, st, reason = rules.validate_entity(data, idx, {
            mode = mode,
            path_id = route.id,
            key_values = rules.is_key_values(args),
            validator = validator,
            link_url = link_url,
        })
    end
    if not fact then
        return deny(conf, ctx, st, reason)
    end
    local ok
    ok, st, reason = rules.check_contexts(fact, idx, link_url)
    if not ok then
        return deny(conf, ctx, st, reason)
    end
    -- E4 (AC-43): without @context and without Link header the entity gets the context of
    -- its type (for a fragment: the only type of the Dataset), else the broker would use the
    -- default vocabulary. On /attrs[/{attr}] it goes into the Link header.
    if not ctx.ngsi_guard.has_link and ATTRS_KINDS[route.kind] then
        if data["@context"] == nil then
            local link
            link, st, reason = rules.default_context_link(idx, fact.types)
            if not link then
                return deny(conf, ctx, st, reason)
            end
            core.request.set_header(ctx, "Link", link)
        end
    elseif not ctx.ngsi_guard.has_link then
        local added
        added, st, reason = rules.add_default_context(data, idx, fact.types, route.attr ~= nil)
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
    if route.kind == "replace_attr" then
        -- Scorpio files a replaced attribute without its name as key under a wrong key, so the
        -- checked fragment goes to the broker with the attribute name as key.
        local wrapped = { [route.attr] = data, ["@context"] = data["@context"] }
        data["@context"] = nil
        raw = cjson.encode(wrapped)
        if not raw then
            return deny(conf, ctx, 400, "the attribute cannot be encoded")
        end
    elseif changed then
        raw = cjson.encode(data)
    end
    set_body(raw)
end


function handlers.create_entity(...)  return write_entity("create", ...) end
function handlers.replace_entity(...) return write_entity("replace", ...) end
function handlers.merge_entity(...)   return write_entity("partial", ...) end
function handlers.append_attrs(...)   return write_entity("partial", ...) end
function handlers.update_attrs(...)   return write_entity("partial", ...) end
function handlers.patch_attr(...)     return write_entity("partial", ...) end
function handlers.replace_attr(...)   return write_entity("replace", ...) end


-- DELETE /entities/{id}/attrs/{attr}: without a Link header the context of the only type of
-- the Dataset.
function handlers.delete_attr(conf, ctx, idx, route, args)
    if not ctx.ngsi_guard.has_link then
        local link, st, reason = rules.default_context_link(idx)
        if not link then
            return deny(conf, ctx, st, reason)
        end
        core.request.set_header(ctx, "Link", link)
    end
end


-- A batch is valid as a whole or not at all: an invalid item stops the whole request.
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
    local facts, st
    facts, st, reason = rules.batch_facts(route.op, data, {
        idx = idx,
        key_values = rules.is_key_values(args),
        update_only = rules.has_option(args, "update"),
        validator = validator,
        link_url = ctx.ngsi_guard.link_context,
    })
    if not facts then
        return deny(conf, ctx, st, reason)
    end
    if route.op == "delete" then
        return
    end
    local added = false
    for i, item in ipairs(data) do
        if not ctx.ngsi_guard.has_link then
            local set
            set, st, reason = rules.add_default_context(item, idx)
            if set == nil then
                return deny(conf, ctx, st, "entry " .. i .. ": " .. reason)
            end
            added = added or set
        end
    end
    if added then
        core.request.set_header(ctx, "Content-Type", "application/ld+json")
    end
    if rules.internal_contexts(data, idx) or added then
        raw = cjson.encode(data)
    end
    set_body(raw)
end


-- POST /entityOperations/query: a read through POST. Only its @context is rewritten.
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
    local changed, s3, b3 = rewrite_contexts(conf, ctx, data, idx, facts.contexts)
    if changed == nil then
        return s3, b3
    end
    if changed then
        raw = cjson.encode(data)
    end
    set_body(raw)
end


-- POST /temporal/entityOperations/query (E8): a read, same rules as /entityOperations/query.
handlers.temporal_query_post = handlers.query_post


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


-- The facts of a subscription request for OPA (C11).
local function subscription_facts(path_id, id)
    return { subscription = { path_id = path_id, id = id, now = ngx.time() } }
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
        allowlist = conf.notification_allowlist,
    })
    if not body then
        return deny(conf, ctx, st, reason)
    end
    local sub_facts = st
    local link_url
    link_url, st, reason = rules.subscription_context(body, idx, internal_link_url(idx, ctx.ngsi_guard),
        ctx.ngsi_guard.slug, "create")
    if link_url == nil then
        return deny(conf, ctx, st, reason)
    end
    local d, s2, b2 = authorize(conf, ctx, subscription_facts(nil, sub_facts.id))
    if not d then
        return s2, b2
    end
    -- Q18 (AC-44): anonymous subscriptions are limited in time only (max_expires_at of OPA),
    -- not in number. Thus no count of the broker list and no lock (no shared dict).
    rules.finish_subscription(body, sub_facts, d)
    set_subscription_context(ctx, link_url)
    local encoded = cjson.encode(body)
    if not encoded then
        return deny(conf, ctx, 400, "the subscription cannot be encoded")
    end
    set_body(encoded)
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
            allowlist = conf.notification_allowlist,
        })
        if not body then
            return deny(conf, ctx, st, reason)
        end
        sub_facts = st
    end
    local d, s2, b2 = authorize(conf, ctx, subscription_facts(route.id))
    if not d then
        return s2, b2
    end
    -- GET and DELETE go to the broker as they are.
    if body then
        rules.finish_subscription(body, sub_facts, d)
        local st, reason
        local g = ctx.ngsi_guard
        local link_url = internal_link_url(idx, g)
        -- Q23: the broker replaces the stored compaction context with the context of every
        -- PATCH, so every PATCH gets the context of the stored jsonldContext (a URL, the same in
        -- any compaction).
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
        local stored = cjson.decode(res.body)
        if type(stored) ~= "table" then
            return deny(conf, ctx, 502, "the broker sent an invalid subscription")
        end
        local target
        target, st, reason = rules.subscription_context(body, idx, link_url, g.slug,
            "patch", stored)
        if target == nil then
            return deny(conf, ctx, st, reason)
        end
        set_subscription_context(ctx, target)
        local patch = cjson.encode(body)
        if not patch then
            return deny(conf, ctx, 400, "the subscription cannot be encoded")
        end
        set_body(patch)
        return
    end
end


-- D1 (AC-3, AC-12): GET jsonldContexts/{id} serves the @context of an entity type of the
-- Dataset; the ID is <URN of the Data structure version>:<entity type> (V-2). The `opa` plugin
-- has checked READ on the Dataset (anonymous only on open data); any other ID is 404. The
-- document comes from the read listener of the context backend,
-- <read base>/<dataset ID>/<context ID> (C3, C12, D16), and holds no internal URL (D2).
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

function _M.access(route_conf, ctx)
    local g = {}
    ctx.ngsi_guard = g

    -- The tenant is always the Dataset of the route; a client value never reaches the broker.
    -- Compressed responses cannot be rewritten.
    core.request.set_header(ctx, TENANT_HEADER, route_conf.dataset_id)
    core.request.set_header(ctx, "Accept-Encoding", nil)

    local conf = with_settings(route_conf)
    if not conf then
        core.log.error("ngsi-ld-guard: the plugin metadata is missing")
        return deny(route_conf, ctx, 503, "the NGSI-LD settings of the gateway are missing")
    end
    g.conf = conf
    local idx = get_index(conf)

    local p, st, reason = rules.parse_path(ctx.var.uri)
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

    local ok
    ok, st, reason = rules.check_temporal(route.kind, ngx.req.get_method(), conf.history_enabled)
    if not ok then
        return deny(conf, ctx, st, reason)
    end

    local length = tonumber(ctx.var.http_content_length)
    if length and length > conf.max_body_bytes then
        return deny(conf, ctx, 413, "the request body is too large")
    end

    -- The context of the Link header must be a context of the Dataset; the broker gets its
    -- internal form. Other link values are dropped.
    local link = core.request.headers(ctx)["Link"]
    if link then
        local url
        url, st, reason = rules.parse_link_header(link)
        if url == nil then
            return deny(conf, ctx, st, reason)
        end
        if url and not rules.context_internal(idx, url) then
            return deny(conf, ctx, 400, "the @context link is not a context of this dataset")
        end
        g.has_link = url and true or false
        g.link_context = url or nil
        core.request.set_header(ctx, "Link",
            url and rules.link_value(rules.to_internal(idx, url)) or nil)
    end

    local args = core.request.get_uri_args(ctx)
    ok, st, reason = rules.check_common_args(args)
    if not ok then
        return deny(conf, ctx, st, reason)
    end

    local code, body = handlers[route.kind](conf, ctx, idx, route, args)
    -- H-7: credentials of the client never go to the broker. Removed after the handler, because
    -- the OPA call of a subscription request sends the identity header (X-Userinfo).
    for _, h in ipairs(CREDENTIAL_HEADERS) do
        core.request.set_header(ctx, h, nil)
    end
    return code, body
end


function _M.header_filter(_, ctx)
    local g = ctx.ngsi_guard
    if not g or g.own_response or not g.conf then
        return
    end
    local conf = g.conf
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


function _M.body_filter(_, ctx)
    local g = ctx.ngsi_guard
    if not g or not g.rewrite_body then
        return
    end
    -- Only the context URLs are rewritten here.
    local body = core.response.hold_body_chunk(ctx)
    if not body then
        return
    end
    ngx.arg[1] = to_public(g.conf, ctx, body)
end


return _M