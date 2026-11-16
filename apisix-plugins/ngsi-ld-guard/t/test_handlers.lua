--
-- SPDX-License-Identifier: EUPL-1.2
-- Copyright (c) 2026 Civitas Connect e. V. and others.
--

-- The handlers of the plugin (ngsi-ld-guard.lua) with stubs for apisix.core, resty.http and
-- ngx. The plugin validates every request itself; for subscription requests it asks OPA who may
-- use which subscription (D10, contract C11) and enforces the decision. A fake OPA records the
-- input and answers with the decision of the test; the owner rules are tested in Rego
-- (authz/rego/test/policy/ngsild_test.rego).
return function(T)
    local cjson, rules, DS, OTHER = T.cjson, T.rules, T.DS, T.OTHER
    local OWNER = "5b0f3c1e-1111-4222-8333-444455556666"
    local OPA_HOST, BROKER_HOST = "civitas-opa:8181", "civitas-scorpio:9090"

    local req, out, calls, opa_inputs, logs
    local opa_answer       -- function(input) -> decision table, or nil (OPA not reachable)
    local broker_answer    -- function(params) -> status, body, headers
    local held             -- the response body that body_filter sees
    local metadata         -- what apisix.plugin.plugin_metadata returns, or nil (not written)

    local plugin_stub = {
        plugin_metadata = function(name)
            if name ~= "ngsi-ld-guard" then
                error("metadata of another plugin: " .. tostring(name))
            end
            return metadata
        end,
    }

    local core_stub = {
        log = {
            warn = function(...) logs[#logs + 1] = table.concat({ ... }) end,
            error = function(...) logs[#logs + 1] = table.concat({ ... }) end,
        },
        json = { encode = function(v) return cjson.encode(v) end },
        schema = { TYPE_METADATA = T.TYPE_METADATA, check = T.validator },
        table = { deepcopy = function(t) return t end },
        request = {
            set_header = function(_, k, v) req.headers[k] = v end,
            header = function(_, k) return req.headers[k] end,
            headers = function() return req.headers end,
            get_uri_args = function() return req.args or {} end,
            set_uri_args = function(_, a) req.sent_args = a end,
            get_body = function() return req.body end,
            get_host = function() return "api.localhost" end,
            get_scheme = function() return "http" end,
        },
        response = {
            set_header = function() end,
            exit = function(status, body)
                out.status, out.body = status, body
                return status, body
            end,
            clear_header_as_body_modified = function() end,
            hold_body_chunk = function() return held end,
        },
    }

    local http_stub = {
        new = function()
            local host
            return {
                set_timeout = function() end,
                parse_uri = function(_, url)
                    local scheme, h, rest = url:match("^(https?)://([^/]+)(.*)$")
                    return { scheme, h, 80, rest }
                end,
                connect = function(_, o) host = o.host return true end,
                request = function(_, params)
                    local status, body, headers
                    if host == OPA_HOST then
                        local input = cjson.decode(params.body).input
                        opa_inputs[#opa_inputs + 1] = input
                        local d = opa_answer(input)
                        if d == nil then
                            return nil, "connection refused"
                        end
                        status, body = 200, cjson.encode({ result = d })
                    else
                        params.host = host
                        calls[#calls + 1] = params
                        status, body, headers = broker_answer(params)
                        if status == nil then
                            return nil, "connection refused"
                        end
                    end
                    local sent = false
                    return {
                        status = status,
                        headers = headers or { ["Content-Type"] = "application/json" },
                        body_reader = function()
                            if sent then
                                return nil
                            end
                            sent = true
                            return body
                        end,
                    }
                end,
                set_keepalive = function() end,
                close = function() end,
            }
        end,
    }

    local ngx_stub = {
        req = {
            get_method = function() return req.method end,
            set_body_data = function(b) req.sent_body = b end,
        },
        decode_base64 = function(s)
            if s:match("^OWNER") then
                return '{"sub":"' .. OWNER .. '"}'
            end
            return nil
        end,
        encode_args = function() return "" end,
        escape_uri = function(s) return s end,
        time = function() return 1760522400 end,
        header = {},
        arg = {},
    }

    -- Load the plugin with the stubs; the module keeps them (local ngx = ngx at load time).
    local stubbed = {
        ["apisix.core"] = core_stub, ["apisix.plugin"] = plugin_stub, ["resty.http"] = http_stub,
        ["resty.jit-uuid"] = { generate_v4 = function() return "L1" end },
    }
    local saved = {}
    for name in pairs(stubbed) do
        saved[name] = package.loaded[name]
    end
    saved["apisix.plugins.ngsi-ld-guard"] = package.loaded["apisix.plugins.ngsi-ld-guard"]
    local saved_ngx = rawget(_G, "ngx")
    for name, mod in pairs(stubbed) do
        package.loaded[name] = mod
    end
    package.loaded["apisix.plugins.ngsi-ld-guard"] = nil
    _G.ngx = ngx_stub
    local ok, plugin = pcall(require, "apisix.plugins.ngsi-ld-guard")
    _G.ngx = saved_ngx
    for name, mod in pairs(saved) do
        package.loaded[name] = mod
    end
    if not ok then
        T.test("handlers: the plugin loads with the stubs", function() error(plugin) end)
        return
    end
    T.plugin = plugin

    -- The route configuration of the Dataset.
    local function conf(changes)
        local c = {}
        for k, v in pairs(T.route_conf) do
            c[k] = v
        end
        for k, v in pairs(changes or {}) do
            c[k] = v
        end
        return c
    end

    -- The plugin metadata (settings of the gateway); REMOVE drops a key.
    local REMOVE = {}
    local function settings(changes)
        local s = { id = "ngsi-ld-guard" }
        for k, v in pairs(T.settings) do
            s[k] = v
        end
        for k, v in pairs(changes or {}) do
            if v == REMOVE then
                s[k] = nil
            else
                s[k] = v
            end
        end
        return s
    end

    local ALLOW = function() return { allow = true } end
    local ctx

    local function call(c, method, path, opts)
        opts = opts or {}
        local headers = {}
        for k, v in pairs(opts.headers or {}) do
            headers[k] = v
        end
        req = { method = method, headers = headers, body = opts.body, args = opts.args }
        out, calls, opa_inputs, logs = {}, {}, {}, {}
        metadata = opts.metadata ~= false and { value = opts.metadata or settings() } or nil
        opa_answer = opts.opa or ALLOW
        broker_answer = opts.broker or function() return 200, "[]" end
        ctx = { var = { uri = "/v1/datasets/" .. DS .. "/parking-api/ngsi-ld/v1/" .. path } }
        plugin.access(c or conf(), ctx)
        return out
    end

    local function facts(i)
        return opa_inputs[i or 1].ngsild.request
    end

    local logged_in = { ["X-Userinfo"] = "OWNER" }
    local own_sub = rules.build_subscription_id(OWNER, "L1")
    local NOTI = '"notification":{"endpoint":{"uri":"https://hooks.stadt-x.de/n",'
        .. '"accept":"application/json"}}'
    local SPOT_PUB = "http://api.localhost:9080/v1/datasets/" .. DS
        .. "/parking-api/ngsi-ld/v1/jsonldContexts/urn:ds:parking:1.0.0:ParkingSpot"
    local SPOT_INT = T.CTX_BASE .. "/urn:ds:parking:1.0.0:ParkingSpot"
    local SITE_INT = T.CTX_BASE .. "/urn:ds:site:1.0.0:ParkingSite"
    local SITE_PUB = "http://api.localhost:9080/v1/datasets/" .. DS
        .. "/parking-api/ngsi-ld/v1/jsonldContexts/urn:ds:site:1.0.0:ParkingSite"
    local spot_link = { Link = '<' .. SPOT_PUB .. '>; rel="' .. rules.CONTEXT_REL .. '"' }

    -- -------------------------------------------------------------------------------------------
    -- The tenant: the Dataset of the route
    -- -------------------------------------------------------------------------------------------

    T.test("handlers: the request goes to the tenant of the Dataset, never to one of the client",
        function()
        local res = call(conf(), "GET", "entities", { headers = { ["NGSILD-Tenant"] = OTHER },
            args = { idPattern = ".*", join = "inline", joinLevel = "5" } })
        T.eq(res.status, nil, "the plugin forwards the request")
        T.eq(req.headers["NGSILD-Tenant"], DS)
        T.eq(#calls, 0, "no own broker call for a read")
        T.eq(req.sent_args, nil, "the query goes to the broker as sent")
    end)

    T.test("handlers: own broker calls of the plugin carry the tenant of the Dataset", function()
        call(conf(), "GET", "subscriptions", { headers = logged_in })
        T.eq(#calls, 1)
        T.eq(calls[1].headers["NGSILD-Tenant"], DS)
        -- a PATCH without entities reads the stored subscription
        call(conf(), "PATCH", "subscriptions/" .. own_sub,
            { headers = { ["X-Userinfo"] = logged_in["X-Userinfo"], ["NGSILD-Tenant"] = OTHER },
              body = '{"isActive":false}',
              broker = function() return 200, '{"id":"' .. own_sub .. '","entities":'
                  .. '[{"type":"ParkingSpot"}]}' end })
        T.eq(#calls, 1)
        T.eq(calls[1].headers["NGSILD-Tenant"], DS)
    end)

    -- -------------------------------------------------------------------------------------------
    -- The OPA input (C11)
    -- -------------------------------------------------------------------------------------------

    T.test("handlers: only subscription requests ask OPA (C11)", function()
        call(conf(), "GET", "subscriptions/" .. own_sub, { headers = { ["X-Userinfo"] = "OWNER",
            ["Authorization"] = "Bearer secret", Cookie = "c=1" },
            broker = function() return 200, '{"id":"' .. own_sub .. '"}' end })
        T.eq(#opa_inputs, 1)
        local input = opa_inputs[1]
        T.eq(input.request.method, "GET")
        T.eq(input.request.path, "/v1/datasets/" .. DS .. "/parking-api/ngsi-ld/v1/subscriptions/"
            .. own_sub)
        T.eq(input.request.headers, { ["X-Userinfo"] = "OWNER" },
            "only the identity header goes to OPA")
        T.eq(input.ngsild.request, { kind = "subscription",
            subscription = { path_id = own_sub, now = 1760522400 } })
        T.eq(input.ngsild.config, { dataset_id = DS, anonymous_max_lifetime_seconds = 3600 })
        local enc = cjson.encode(input)
        T.ok(not enc:find("secret", 1, true), "no credentials: " .. enc)
        T.ok(not req.headers.Authorization and not req.headers.Cookie,
            "no credentials to the broker (H-7)")
        -- reads, writes, queries and contexts make no OPA call
        for _, c in ipairs({
            { "GET", "entities" }, { "GET", "types" }, { "GET", "temporal/entities" },
            { "POST", "entityOperations/query", '{"type":"Query"}' },
            { "POST", "entities", '{"id":"' .. T.id("ParkingSpot:1")
                .. '","type":"ParkingSpot","status":"free"}' },
            { "GET", "jsonldContexts/urn:ds:parking:1.0.0:ParkingSpot" },
        }) do
            local res = call(conf(), c[1], c[2], { headers = logged_in, body = c[3],
                broker = function() return 200, "{}" end })
            T.ok(res.status == nil or res.status == 200, c[2])
            T.eq(#opa_inputs, 0, c[1] .. " " .. c[2])
        end
    end)

    T.test("handlers: without the plugin metadata every request is 503, in the tenant of the "
        .. "Dataset", function()
        for _, c in ipairs({ { "GET", "entities" }, { "GET", "subscriptions" },
                             { "GET", "jsonldContexts/urn:ds:parking:1.0.0:ParkingSpot" } }) do
            local res = call(conf(), c[1], c[2], { metadata = false, headers = {
                ["NGSILD-Tenant"] = OTHER, ["X-Userinfo"] = "OWNER" } })
            T.eq(res.status, 503, c[2])
            T.ok(res.body:find("the NGSI-LD settings of the gateway are missing", 1, true), res.body)
            T.eq(req.headers["NGSILD-Tenant"], DS, "the tenant is set before the check")
            T.eq(#calls, 0)
            T.eq(#opa_inputs, 0)
            T.ok(logs[1] and logs[1]:find("plugin metadata is missing", 1, true), "logged")
        end
    end)

    T.test("handlers: a changed setting applies to the next request of the same route", function()
        local route = conf()
        T.eq(call(route, "GET", "temporal/entities").status, nil, "history on")
        T.eq(call(route, "GET", "temporal/entities",
            { metadata = settings({ history_enabled = false }) }).status, 503, "history off")
        T.eq(call(route, "GET", "temporal/entities").status, nil, "history on again")
    end)

    T.test("handlers: a write is validated by the plugin; the Link context goes internal",
        function()
        local path = "entities/" .. T.id("ParkingSpot:1") .. "/attrs"
        local res = call(conf(), "PATCH", path, { headers = { Link = spot_link.Link },
            body = '{"status":{"value":"free"}}' })
        T.eq(res.status, nil, "forwarded")
        T.ok(req.sent_body, "the body goes to the broker")
        T.eq(req.headers.Link, rules.link_value(SPOT_INT), "internal form of the Link context")
        res = call(conf(), "PATCH", path, { headers = { Link = spot_link.Link },
            body = '{"status":{"value":"free"},"colour":{"value":"red"}}' })
        T.eq(res.status, 400)
        T.ok(res.body:find("attribute colour is not defined for this dataset", 1, true), res.body)
        T.eq(req.sent_body, nil)
        T.eq(#opa_inputs, 0)
    end)

    T.test("handlers: a replaced attribute goes to the broker with its name as key", function()
        local path = "entities/" .. T.id("ParkingSpot:1") .. "/attrs/capacity"
        local res = call(conf(), "PUT", path, { headers = { Link = spot_link.Link },
            body = '{"type":"Property","value":4}' })
        T.eq(res.status, nil, "forwarded")
        T.eq(T.json(req.sent_body), { capacity = { type = "Property", value = 4 } })
        -- a body context stays at the top, in its internal form
        res = call(conf(), "PUT", path, {
            body = '{"type":"Property","value":4,"@context":"' .. SPOT_PUB .. '"}' })
        T.eq(res.status, nil)
        T.eq(T.json(req.sent_body), { capacity = { type = "Property", value = 4 },
                                      ["@context"] = SPOT_INT })
    end)

    T.test("handlers: the owner changes the own subscription; the context stays the stored one",
        function()
        local stored = '{"id":"' .. own_sub .. '","type":"Subscription","jsonldContext":"'
            .. SPOT_PUB .. '","entities":[{"type":"urn:ds:parking#ParkingSpot"}]}'
        local function patch(body, headers)
            local h = { ["X-Userinfo"] = "OWNER" }
            for k, v in pairs(headers or {}) do
                h[k] = v
            end
            return call(conf(), "PATCH", "subscriptions/" .. own_sub, { headers = h, body = body,
                broker = function() return 200, stored end })
        end
        for _, body in ipairs({ '{"isActive":false}', '{"description":"d"}',
                                '{"description":"d","@context":"' .. SPOT_PUB .. '"}',
                                '{"description":"d","jsonldContext":"' .. SPOT_PUB .. '"}' }) do
            local res = patch(body)
            T.eq(res.status, nil, body)
            T.eq(req.headers.Link, rules.link_value(SPOT_INT), "the stored context as Link")
            T.eq(req.headers["Content-Type"], "application/json")
            local sent = T.json(req.sent_body)
            T.eq(sent.jsonldContext, nil, "the broker rejects jsonldContext in a change")
            T.eq(sent["@context"], nil)
            T.eq(#calls, 1, "one read of the stored subscription")
        end
        T.eq(patch('{"isActive":false}', { Link = spot_link.Link }).status, nil)
        -- another context, or a member that only a new subscription can set
        local res = patch('{"jsonldContext":"' .. SITE_PUB .. '"}')
        T.eq(res.status, 400)
        T.ok(res.body:find("cannot change", 1, true), res.body)
        res = patch('{"entities":[{"type":"ParkingSpot"}]}')
        T.eq(res.status, 400)
        T.ok(res.body:find("create a new subscription", 1, true), res.body)
    end)

    T.test("handlers: a change of a subscription stops when the stored one cannot be read",
        function()
        local error_body = '{"type":"https://uri.etsi.org/ngsi-ld/errors/InternalError",'
            .. '"title":"x"}'
        for _, c in ipairs({ { 404, "{}", 404, "does not exist" },
                             { 500, error_body, 502, "did not return" },
                             { 200, "not json", 502, "invalid subscription" },
                             { 200, '"x"', 502, "invalid subscription" } }) do
            local res = call(conf(), "PATCH", "subscriptions/" .. own_sub, {
                headers = { ["X-Userinfo"] = "OWNER" }, body = '{"isActive":false}',
                broker = function() return c[1], c[2] end })
            T.eq(res.status, c[3], c[2])
            T.ok(res.body:find(c[4], 1, true), res.body)
            T.eq(req.sent_body, nil, "the change does not go to the broker")
        end
    end)

    T.test("handlers: a Link context of another dataset is 400 for every request", function()
        local foreign = { Link = '<https://example.org/c.jsonld>; rel="' .. rules.CONTEXT_REL .. '"' }
        for _, c in ipairs({ { "GET", "entities" }, { "GET", "subscriptions" } }) do
            local res = call(conf(), c[1], c[2], { headers = { Link = foreign.Link,
                ["X-Userinfo"] = "OWNER" } })
            T.eq(res.status, 400, c[2])
            T.ok(res.body:find("the @context link is not a context of this dataset", 1, true))
            T.eq(#calls, 0)
            T.eq(#opa_inputs, 0)
        end
    end)

    T.test("handlers: a fragment without type is checked against the types of its context; no "
        .. "broker call", function()
        -- The values are checked in test_entities (this stub of core.schema accepts any value).
        local site_link = { Link = '<' .. SITE_INT .. '>; rel="' .. rules.CONTEXT_REL .. '"' }
        local res = call(conf(), "PATCH", "entities/" .. T.id("ParkingSite:1") .. "/attrs", {
            headers = site_link, body = '{"capacity":{"value":-1}}' })
        T.eq(res.status, nil, "allowed: the context defines the attribute")
        T.eq(#calls, 0, "no lookup of the stored entity")
        res = call(conf(), "PATCH", "entities/" .. T.id("ParkingSite:1") .. "/attrs", {
            headers = spot_link, body = '{"address":{"value":"Main St 1"}}' })
        T.eq(res.status, 400, "the context does not define the attribute")
        T.ok(res.body:find("does not define the attribute address", 1, true), res.body)
        res = call(conf(), "PATCH", "entities/" .. T.id("ParkingSite:1") .. "/attrs", {
            body = '{"capacity":{"value":-1}}' })
        T.eq(res.status, 400, "without context and with two types")
        T.ok(res.body:find("send @context or a Link header", 1, true), res.body)
        -- refParkingSite is a Relationship in every type that declares it
        res = call(conf(), "PATCH", "entities/" .. T.id("ParkingSpot:1") .. "/attrs", {
            headers = spot_link, body = '{"refParkingSite":{"type":"Property","value":1}}' })
        T.eq(res.status, 400)
        T.eq(#opa_inputs, 0)
    end)

    T.test("handlers: DELETE of an attribute without Link needs a Dataset with one type",
        function()
        local path = "entities/" .. T.id("ParkingSpot:1") .. "/attrs/status"
        T.eq(call(conf(), "DELETE", path).status, 400)
        T.eq(call(conf(), "DELETE", path, { headers = spot_link }).status, nil)
        T.eq(#calls, 0)
        T.eq(#opa_inputs, 0)
    end)

    T.test("handlers: subscription facts: the new ID and the time (C11)", function()
        call(conf(), "POST", "subscriptions", { headers = logged_in,
            body = '{"entities":[{"type":"ParkingSpot"}],' .. NOTI .. '}' })
        T.eq(facts(), { kind = "create_subscription",
            subscription = { id = own_sub, now = 1760522400 } })
    end)

    -- -------------------------------------------------------------------------------------------
    -- Enforcement
    -- -------------------------------------------------------------------------------------------

    local function denied_by(status, reason)
        return function() return { allow = false, status = status, reason = reason } end
    end

    T.test("handlers: a denial of OPA is the answer; nothing reaches the broker", function()
        for _, c in ipairs({
            { "GET", "subscriptions" }, { "GET", "subscriptions/" .. own_sub },
            { "DELETE", "subscriptions/" .. own_sub },
            { "PATCH", "subscriptions/" .. own_sub, '{"isActive":false}' },
            { "POST", "subscriptions", '{"entities":[{"type":"ParkingSpot"}],' .. NOTI .. '}' },
        }) do
            local res = call(conf(), c[1], c[2], { headers = { ["X-Userinfo"] = "OWNER",
                Link = spot_link.Link }, body = c[3],
                opa = denied_by(404, "the subscription belongs to another client") })
            T.eq(res.status, 404, c[1] .. " " .. c[2])
            T.ok(res.body:find("the subscription belongs to another client", 1, true), c[2])
            T.eq(#calls, 0, c[2] .. ": no broker call")
            T.eq(req.sent_body, nil, c[2] .. ": no body for the broker")
        end
    end)

    T.test("handlers: the Temporal API: history switch and read-only (AC-21 to AC-23)", function()
        T.eq(call(conf(), "GET", "temporal/entities").status, nil)
        T.eq(call(conf(), "POST", "temporal/entityOperations/query",
            { body = '{"type":"Query"}' }).status, nil)
        T.eq(call(conf(), "PATCH", "temporal/entities/" .. T.id("ParkingSpot:1")).status, 405)
        T.eq(call(conf(), "GET", "temporal/entityOperations/query").status, 405)
        local off = { metadata = settings({ history_enabled = false }) }
        local res = call(conf(), "GET", "temporal/entities", off)
        T.eq(res.status, 503)
        T.ok(res.body:find("the history is not available for this dataset", 1, true))
        T.eq(call(conf(), "PATCH", "temporal/entities/" .. T.id("ParkingSpot:1"), off).status, 503,
            "503 before 405")
        T.eq(call(conf(), "GET", "entities", off).status, nil,
            "the history switch is for temporal only")
        T.eq(#opa_inputs, 0)
    end)

    T.test("handlers: a target outside the allowlist is 403 without OPA (AC-29)", function()
        local res = call(conf(), "POST", "subscriptions", { headers = logged_in,
            body = '{"entities":[{"type":"ParkingSpot"}],"notification":{"endpoint":'
                .. '{"uri":"https://evil.example/n"}}}' })
        T.eq(res.status, 403)
        T.ok(res.body:find("not in the allowlist", 1, true))
        T.eq(#opa_inputs, 0)
        T.eq(#calls, 0)
    end)

    T.test("handlers: fail closed when OPA cannot be asked or sends no decision", function()
        for _, answer in ipairs({ function() return nil end, function() return {} end,
                                  function() return { allow = "yes" } end }) do
            local res = call(conf(), "GET", "subscriptions", { headers = logged_in, opa = answer })
            T.eq(res.status, 503)
            T.ok(res.body:find("authorization service is not available", 1, true))
            T.eq(#calls, 0)
        end
        -- without opa_url
        local res = call(conf(), "GET", "subscriptions", { headers = logged_in,
            metadata = settings({ opa_url = REMOVE }) })
        T.eq(res.status, 503)
        T.eq(#opa_inputs, 0)
    end)

    T.test("handlers: form errors are answered before OPA is asked", function()
        T.eq(call(conf(), "GET", "entities", { args = { entityMap = "true" } }).status, 400)
        T.eq(#opa_inputs, 0)
        T.eq(call(conf(), "POST", "entities", { body = "{" }).status, 400)
        T.eq(#opa_inputs, 0)
        T.eq(call(conf(), "GET", "entityMap").status, 403)
        T.eq(#opa_inputs, 0)
    end)

    T.test("handlers: no denial is logged with the user ID or query values (R-21)", function()
        call(conf(), "GET", "subscriptions", { headers = logged_in, args = { q = "a==\"q-secret\"" },
            opa = denied_by(403, "the user ID cannot be used in a subscription ID") })
        for _, l in ipairs(logs) do
            T.ok(not l:find(OWNER, 1, true) and not l:find("q-secret", 1, true), l)
        end
    end)

    -- -------------------------------------------------------------------------------------------
    -- GET jsonldContexts/{id} (D1, D14, D16): the document comes from the read listener of the
    -- context backend, <read base>/<dataset ID>/<context ID> (C3, C12)
    -- -------------------------------------------------------------------------------------------

    local CTX_ID = "urn:ds:parking:1.0.0:ParkingSpot"
    local CTX_DOC = '{"@context":{"status":"https://schema.example/status"}}'

    local function context_backend(status, body)
        return function() return status, body, { ["Content-Type"] = "application/ld+json" } end
    end

    T.test("handlers: jsonldContexts/{id} reads the folder of the Dataset (D16, C3)", function()
        local res = call(conf(), "GET", "jsonldContexts/" .. CTX_ID,
            { broker = context_backend(200, CTX_DOC) })
        T.eq(res.status, 200)
        T.eq(res.body, CTX_DOC)
        T.eq(#calls, 1)
        T.eq(calls[1].method, "GET")
        T.eq(calls[1].host, "civitas-ngsild-contexts:8080")
        T.eq(calls[1].path, "/" .. DS .. "/" .. CTX_ID)
        T.eq(#opa_inputs, 0)
    end)

    T.test("handlers: jsonldContexts/{id} not in C3 is 404 without a backend call (AC-4)",
        function()
        for _, id in ipairs({ "urn:other:1.0.0:ParkingSpot", "urn:ds:parking:1.0.0",
                              "urn:ds:parking:1.1.0:ParkingSpot" }) do
            local res = call(conf(), "GET", "jsonldContexts/" .. id,
                { broker = context_backend(200, CTX_DOC) })
            T.eq(res.status, 404, id)
            T.eq(#calls, 0, id .. ": no backend call")
        end
    end)

    T.test("handlers: backend 404 for an ID in C3 is 502 with an error log (D14)", function()
        local res = call(conf(), "GET", "jsonldContexts/" .. CTX_ID,
            { broker = context_backend(404, "<html>404 Not Found</html>") })
        T.eq(res.status, 502)
        T.eq(T.json(res.body).type, rules.ERROR_BASE .. "InternalError")
        T.eq(T.json(res.body).title, "@context not available", "the title names the @context (K-3)")
        T.ok(not res.body:find("404 Not Found", 1, true), "no backend body for the client")
        T.eq(#calls, 1)
        local found = false
        for _, l in ipairs(logs) do
            if l:find("no document", 1, true) and l:find(CTX_ID, 1, true) then
                found = true
            end
        end
        T.ok(found, "an error log names the context ID: " .. table.concat(logs, " | "))
    end)

    T.test("handlers: other backend faults of jsonldContexts/{id} are 502 or 503", function()
        local res = call(conf(), "GET", "jsonldContexts/" .. CTX_ID,
            { broker = context_backend(500, "x") })
        T.eq(res.status, 502)
        T.eq(T.json(res.body).title, "@context not available", "the title names the @context (K-3)")
        T.eq(call(conf(), "GET", "jsonldContexts/" .. CTX_ID,
            { broker = context_backend(nil) }).status, 503)
    end)

    T.test("handlers: internal context URLs of the Dataset folder become public (D1, D16)",
        function()
        local own = T.CTX_BASE .. "/" .. CTX_ID
        local foreign = T.CTX_READ .. "/" .. OTHER .. "/" .. CTX_ID
        call(conf(), "GET", "entities")
        ngx_stub.header = { ["Content-Type"] = "application/json",
                            Link = '<' .. own .. '>; rel="' .. rules.CONTEXT_REL .. '", '
                                .. '</ngsi-ld/v1/entities?offset=20>; rel="next"' }
        plugin.header_filter(conf(), ctx)
        T.eq(ngx_stub.header.Link, '<http://api.localhost:9080/v1/datasets/' .. DS
            .. '/parking-api/ngsi-ld/v1/jsonldContexts/' .. CTX_ID .. '>; rel="'
            .. rules.CONTEXT_REL .. '"', "public form, paging link removed (H-4)")
        held = '[{"id":"x","note":{"type":"Property","value":"' .. own .. ' ' .. foreign .. '"}}]'
        plugin.body_filter(conf(), ctx)
        held = nil
        T.eq(T.json(ngx_stub.arg[1])[1].note.value, "http://api.localhost:9080/v1/datasets/" .. DS
            .. "/parking-api/ngsi-ld/v1/jsonldContexts/" .. CTX_ID .. " " .. foreign,
            "only the folder of this Dataset is rewritten")
        ngx_stub.header, ngx_stub.arg = {}, {}
    end)

    T.test("handlers: the Location of a created resource is below the named API", function()
        call(conf(), "POST", "entities", { body = '{"id":"' .. T.id("ParkingSpot:1")
            .. '","type":"ParkingSpot","status":"free"}' })
        ngx_stub.header = { Location = "/ngsi-ld/v1/entities/" .. T.id("ParkingSpot:1") }
        plugin.header_filter(conf(), ctx)
        T.eq(ngx_stub.header.Location, "/v1/datasets/" .. DS .. "/parking-api/ngsi-ld/v1/entities/"
            .. T.id("ParkingSpot:1"))
        ngx_stub.header = {}
    end)

    T.test("handlers: an absolute Location of the broker is below the named API", function()
        call(conf(), "POST", "entities", { body = '{"id":"' .. T.id("ParkingSpot:1")
            .. '","type":"ParkingSpot","status":"free"}' })
        ngx_stub.header = { Location = T.settings.broker_url .. "/ngsi-ld/v1/entities/"
            .. T.id("ParkingSpot:1") }
        plugin.header_filter(conf(), ctx)
        T.eq(ngx_stub.header.Location, "/v1/datasets/" .. DS .. "/parking-api/ngsi-ld/v1/entities/"
            .. T.id("ParkingSpot:1"), "the internal broker URL never reaches the client")
        ngx_stub.header = {}
    end)

    -- -------------------------------------------------------------------------------------------
    -- Rewrites after the decision
    -- -------------------------------------------------------------------------------------------

    T.test("handlers: a write without @context gets the internal context of its type (E4)",
        function()
        call(conf(), "POST", "entities", { body = '{"id":"' .. T.id("ParkingSpot:1")
            .. '","type":"ParkingSpot","status":"free"}' })
        T.eq(T.json(req.sent_body)["@context"], SPOT_INT)
        T.eq(req.headers["Content-Type"], "application/ld+json")
        call(conf(), "POST", "entities", { body = '{"@context":"' .. SPOT_PUB .. '","id":"'
            .. T.id("ParkingSpot:1") .. '","type":"ParkingSpot","status":"free"}' })
        T.eq(T.json(req.sent_body)["@context"], SPOT_INT, "public form becomes internal")
    end)

    T.test("handlers: a batch is valid as a whole or not at all (AC-19)", function()
        local body = '[{"id":"' .. T.id("ParkingSpot:1") .. '","type":"ParkingSpot",'
            .. '"status":"free"},{"id":"' .. T.id("ParkingSite:1") .. '","type":"ParkingSite"}]'
        local res = call(conf(), "POST", "entityOperations/create", { headers = logged_in,
            body = body })
        T.eq(res.status, nil, "forwarded as one request")
        local sent = T.json(req.sent_body)
        T.eq(sent[1]["@context"], SPOT_INT)
        T.eq(sent[2]["@context"], SITE_INT)
        T.eq(#calls, 0)
        -- one invalid entry: the whole batch is 400
        res = call(conf(), "POST", "entityOperations/create", { body = '[{"id":"'
            .. T.id("ParkingSpot:1") .. '","type":"ParkingSpot","status":{"type":"Relationship",'
            .. '"object":"x"}},{"id":"'
            .. T.id("ParkingSite:1") .. '","type":"ParkingSite"}]' })
        T.eq(res.status, 400)
        T.eq(#opa_inputs, 0)
        T.eq(req.sent_body, nil)
        -- an undeclared attribute in one entry rejects the whole batch
        res = call(conf(), "POST", "entityOperations/create", { body = '[{"id":"'
            .. T.id("ParkingSpot:1") .. '","type":"ParkingSpot","status":"free"},{"id":"'
            .. T.id("ParkingSite:1") .. '","type":"ParkingSite","colour":"red"}]' })
        T.eq(res.status, 400)
        T.ok(res.body:find("entry 2: attribute colour is not defined for this dataset", 1, true),
            res.body)
        T.eq(req.sent_body, nil)
        -- a batch delete goes to the broker as sent
        res = call(conf(), "POST", "entityOperations/delete",
            { body = '["' .. T.id("ParkingSpot:1") .. '"]' })
        T.eq(res.status, nil)
        T.eq(req.sent_body, nil, "the body is not changed")
    end)

    T.test("handlers: the lifetime of OPA caps an anonymous subscription (AC-31)", function()
        call(conf(), "POST", "subscriptions", {
            body = '{"entities":[{"type":"ParkingSpot"}],' .. NOTI
                .. ',"expiresAt":"2030-01-01T00:00:00Z"}',
            opa = function() return { allow = true, max_expires_at = 1760522400 + 3600 } end })
        local sent = T.json(req.sent_body)
        T.eq(sent.expiresAt, "2025-10-15T11:00:00Z")
        T.ok(sent.id:find(":anonymous:L1", 1, true))
        T.eq(sent.entities, { { type = "ParkingSpot" } }, "the selectors stay as sent")
    end)

    T.test("handlers: the list has only the subscriptions that OPA shows (AC-26)", function()
        local other = rules.build_subscription_id("someone-else", "L2")
        local res = call(conf(), "GET", "subscriptions", { headers = logged_in,
            broker = function() return 200, '[{"id":"' .. own_sub .. '"},{"id":"' .. other .. '"}]' end,
            opa = function(input)
                local r = input.ngsild.response
                if r then
                    T.eq(r.subscription_ids, { own_sub, other })
                    return { allow = true, visible_subscriptions = { own_sub } }
                end
                return { allow = true }
            end })
        T.eq(res.status, 200)
        T.eq(#T.json(res.body), 1)
        T.eq(T.json(res.body)[1].id, own_sub)
    end)

    T.test("handlers: GET and DELETE of one subscription go to the broker after the decision",
        function()
        for _, method in ipairs({ "GET", "DELETE" }) do
            local res = call(conf(), method, "subscriptions/" .. own_sub, { headers = logged_in })
            T.eq(res.status, nil, method)
            T.eq(#calls, 0, method)
            T.eq(req.headers["NGSILD-Tenant"], DS, method)
        end
    end)

    T.test("handlers: /types and /attributes are answered by the broker of the tenant", function()
        for _, path in ipairs({ "types", "types/ParkingSpot", "attributes", "attributes/status" }) do
            local res = call(conf(), "GET", path, { args = { details = "true" } })
            T.eq(res.status, nil, path)
            T.eq(#calls, 0, path)
            T.eq(req.headers["NGSILD-Tenant"], DS)
        end
    end)
end
