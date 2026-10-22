--
-- SPDX-License-Identifier: EUPL-1.2
-- Copyright (c) 2026 Civitas Connect e. V. and others.
--

-- The handlers of the plugin (ngsi-ld-guard.lua) with stubs for apisix.core, resty.http, the DNS
-- resolver and ngx. D10 (contract C11): the plugin sends the facts of a request to OPA and
-- enforces the decision. A fake OPA records the input and answers with the decision of the test;
-- the rules themselves are tested in Rego (authz/rego/test/policy/ngsild_test.rego).
return function(T)
    local cjson, rules, DS, OTHER = T.cjson, T.rules, T.DS, T.OTHER
    local OWNER = "5b0f3c1e-1111-4222-8333-444455556666"
    local OPA_HOST, BROKER_HOST = "civitas-opa:8181", "civitas-scorpio:9090"

    local req, out, calls, opa_inputs, logs
    local opa_answer       -- function(input) -> decision table, or nil (OPA not reachable)
    local broker_answer    -- function(params) -> status, body, headers
    local dns_answers      -- host -> list of addresses

    local core_stub = {
        log = {
            warn = function(...) logs[#logs + 1] = table.concat({ ... }) end,
            error = function(...) logs[#logs + 1] = table.concat({ ... }) end,
        },
        json = { encode = function(v) return cjson.encode(v) end },
        schema = { check = function() return true end },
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
            hold_body_chunk = function() end,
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

    local resolver_stub = {
        TYPE_A = 1, TYPE_AAAA = 28,
        new = function(self)
            return {
                TYPE_A = 1, TYPE_AAAA = 28,
                query = function(_, name, o)
                    local list = dns_answers[name]
                    if not list then
                        return { errcode = 3, errstr = "name error" }
                    end
                    local answers = {}
                    for _, a in ipairs(list) do
                        local v6 = a:find(":", 1, true) ~= nil
                        if (o.qtype == 28) == v6 then
                            answers[#answers + 1] = { address = a, type = o.qtype }
                        end
                    end
                    return answers
                end,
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
        ["apisix.core"] = core_stub, ["resty.http"] = http_stub,
        ["resty.lrucache"] = { new = function() return { get = function() end,
                                                         set = function() end } end },
        ["resty.jit-uuid"] = { generate_v4 = function() return "L1" end },
        ["resty.dns.resolver"] = resolver_stub,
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
    -- The resolver is required at call time: it stays stubbed while the tests run.
    for name, mod in pairs(saved) do
        if name ~= "resty.dns.resolver" then
            package.loaded[name] = mod
        end
    end
    if not ok then
        T.test("handlers: the plugin loads with the stubs", function() error(plugin) end)
        return
    end

    local function conf(changes)
        local c = {}
        for k, v in pairs(T.conf) do
            c[k] = v
        end
        c.opa_url = "http://" .. OPA_HOST
        c.opa_policy = "civitas/ngsild/decision"
        c.max_body_bytes = 1048576
        c.max_batch_entities = 1000
        c.max_response_bytes = 10485760
        c.max_count_queries = 100
        c.subscriptions_enabled = true
        c.writes_enabled = false
        for k, v in pairs(changes or {}) do
            c[k] = v
        end
        return c
    end

    local ALLOW = function() return { allow = true, entries = {} } end

    local function call(c, method, path, opts)
        opts = opts or {}
        local headers = {}
        for k, v in pairs(opts.headers or {}) do
            headers[k] = v
        end
        req = { method = method, headers = headers, body = opts.body, args = opts.args }
        out, calls, opa_inputs, logs = {}, {}, {}, {}
        opa_answer = opts.opa or ALLOW
        broker_answer = opts.broker or function() return 200, "[]" end
        dns_answers = opts.dns or {}
        local ctx = { var = { uri = "/v1/datasets/" .. (opts.ds or DS) .. "/parking-api/ngsi-ld/v1/"
                              .. path } }
        plugin.access(c or conf(), ctx)
        return out
    end

    local function facts(i)
        return opa_inputs[i or 1].ngsild.request
    end

    local logged_in = { ["X-Userinfo"] = "OWNER" }
    local own_sub = rules.build_subscription_id(DS, OWNER, "L1")
    local NOTI = '"notification":{"endpoint":{"uri":"https://hooks.stadt-x.de/n",'
        .. '"accept":"application/json"}}'

    -- -------------------------------------------------------------------------------------------
    -- The OPA input (C11)
    -- -------------------------------------------------------------------------------------------

    T.test("handlers: the OPA input has the facts, the identity and the configuration (C11)",
        function()
        call(conf(), "GET", "entities", { headers = { ["X-Userinfo"] = "OWNER",
            ["Authorization"] = "Bearer secret", Cookie = "c=1" },
            args = { id = T.id("ParkingSpot:1") .. "," .. T.id("ParkingSpot:2", OTHER),
                     idPattern = "^urn:ngsi-ld:" .. DS .. ":P.*", joinLevel = "1",
                     join = "inline", q = "status==\"secret\"" } })
        T.eq(#opa_inputs, 1)
        local input = opa_inputs[1]
        T.eq(input.request.method, "GET")
        T.eq(input.request.path, "/v1/datasets/" .. DS .. "/parking-api/ngsi-ld/v1/entities")
        T.eq(input.request.headers, { ["X-Userinfo"] = "OWNER" },
            "only the identity header goes to OPA")
        local f = input.ngsild.request
        T.eq(f.kind, "query_entities")
        T.eq(f.path_dataset, DS)
        T.eq(f.ids, { T.id("ParkingSpot:1"), T.id("ParkingSpot:2", OTHER) })
        T.eq(f.id_patterns, { "urn:ngsi-ld:" .. DS .. ":P" })
        T.eq(f.join_level, 1)
        local enc = cjson.encode(input)
        T.ok(not enc:find("secret", 1, true), "no query values and no credentials: " .. enc)
        local c = input.ngsild.config
        T.eq(c.dataset_id, DS)
        T.eq(c.broker_url, nil, "no broker URL")
        T.eq(c.opa_url, nil)
        T.eq(c.entity_types[1].value_schemas, nil, "no value schemas")
        T.eq(c.entity_types[1].attributes.status, "Property")
        T.eq(c.notification_allowlist, { "https://*.stadt-x.de/" })
        T.eq(c.subscriptions_enabled, true)
        T.eq(c.writes_enabled, false, "the switch of the route goes to OPA (R-41)")
    end)

    T.test("handlers: secure defaults of the switches; the history is on by default (R-42)",
        function()
        local p = plugin.schema.properties
        T.eq(p.writes_enabled.default, false)
        T.eq(p.subscriptions_enabled.default, false)
        T.eq(p.history_enabled.default, true, "D-e")
        T.eq(p.opa_policy.default, "civitas/ngsild/decision")
        local required = {}
        for _, k in ipairs(plugin.schema.required) do
            required[k] = true
        end
        T.ok(required.opa_url, "without OPA no decision")
    end)

    T.test("handlers: the Dataset of the path is a fact (also another one)", function()
        call(conf(), "GET", "entities", { ds = OTHER })
        T.eq(facts().path_dataset, OTHER)
    end)

    T.test("handlers: write facts: the entity, the path ID and the Link context", function()
        local pub = "http://api.localhost:9080/v1/datasets/" .. DS
            .. "/parking-api/ngsi-ld/v1/jsonldContexts/urn:ds:parking:1.0.0:ParkingSpot"
        call(conf(), "PATCH", "entities/" .. T.id("ParkingSpot:1") .. "/attrs", {
            headers = { ["X-Userinfo"] = "OWNER", Link = '<' .. pub .. '>; rel="'
                .. rules.CONTEXT_REL .. '"' },
            body = '{"status":{"value":"free"},"colour":{"value":"red"}}' })
        local f = facts()
        T.eq(f.kind, "update_attrs")
        T.eq(f.path_id, T.id("ParkingSpot:1"))
        T.eq(f.link_context, pub)
        T.eq(f.entities[1].ref_id, T.id("ParkingSpot:1"))
        T.eq(f.entities[1].attributes, { "colour", "status" })
        T.eq(#calls, 0, "the plugin forwards the request; it makes no own broker call")
        T.ok(req.sent_body, "the body goes to the broker")
        T.eq(req.headers.Link, rules.link_value(
            "http://civitas-ngsild-contexts:8080/3f6c2a1e-0000-4000-8000-000000000001/urn:ds:parking:1.0.0:ParkingSpot"),
            "internal form of the Link context")
    end)

    T.test("handlers: subscription facts: ID, target with addresses, time (C11)", function()
        call(conf(), "POST", "subscriptions", { headers = logged_in,
            body = '{"entities":[{"type":"ParkingSpot"}],' .. NOTI .. '}',
            dns = { ["hooks.stadt-x.de"] = { "93.184.215.14", "2606:2800:21f:cb07::1" } } })
        local s = facts().subscription
        T.eq(s.id, own_sub)
        T.eq(s.target, "https://hooks.stadt-x.de/n")
        T.eq(s.addresses, { "93.184.215.14", "2606:2800:21f:cb07::1" })
        T.eq(s.now, 1760522400)
    end)

    T.test("handlers: no DNS lookup for a target that cannot pass, or with resolve_targets off",
        function()
        call(conf(), "POST", "subscriptions", { headers = logged_in,
            body = '{"entities":[{"type":"ParkingSpot"}],"notification":{"endpoint":'
                .. '{"uri":"https://evil.example.org/"}}}',
            dns = { ["evil.example.org"] = { "93.184.215.14" } } })
        T.eq(facts().subscription.addresses, nil)
        call(conf({ resolve_targets = false }), "POST", "subscriptions", { headers = logged_in,
            body = '{"entities":[{"type":"ParkingSpot"}],' .. NOTI .. '}',
            dns = { ["hooks.stadt-x.de"] = { "93.184.215.14" } } })
        T.eq(facts().subscription.addresses, nil)
        -- a name without answer: an empty list (OPA rejects it, fail closed)
        call(conf(), "POST", "subscriptions", { headers = logged_in,
            body = '{"entities":[{"type":"ParkingSpot"}],' .. NOTI .. '}', dns = {} })
        T.eq(cjson.encode(facts().subscription.addresses), "[]")
    end)

    -- -------------------------------------------------------------------------------------------
    -- Enforcement
    -- -------------------------------------------------------------------------------------------

    local function denied_by(status, reason)
        return function() return { allow = false, status = status, reason = reason } end
    end

    T.test("handlers: a denial of OPA is the answer; nothing reaches the broker", function()
        for _, c in ipairs({
            { "GET", "entities" }, { "GET", "entities/" .. T.id("ParkingSpot:1") },
            { "POST", "entityOperations/query", '{"type":"Query"}' },
            { "GET", "types" }, { "GET", "attributes/status" },
            { "GET", "jsonldContexts/urn:ds:parking:1.0.0:ParkingSpot" },
            { "GET", "temporal/entities" },
            { "POST", "entities", '{"id":"' .. T.id("ParkingSpot:1")
                .. '","type":"ParkingSpot","status":"free"}' },
            { "DELETE", "entities/" .. T.id("ParkingSpot:1") .. "/attrs/status" },
            { "GET", "subscriptions" }, { "DELETE", "subscriptions/" .. own_sub },
            { "POST", "subscriptions", '{"entities":[{"type":"ParkingSpot"}],' .. NOTI .. '}' },
        }) do
            local res = call(conf(), c[1], c[2], { headers = logged_in, body = c[3],
                opa = denied_by(404, "the entity is not in this dataset") })
            T.eq(res.status, 404, c[1] .. " " .. c[2])
            T.ok(res.body:find("the entity is not in this dataset", 1, true), c[2])
            T.eq(#calls, 0, c[2] .. ": no broker call")
            T.eq(req.sent_body, nil, c[2] .. ": no body for the broker")
        end
    end)

    T.test("handlers: the status of OPA is kept (403, 405, 503)", function()
        T.eq(call(conf(), "PATCH", "temporal/entities/" .. T.id("ParkingSpot:1"),
            { opa = denied_by(405, "the temporal API is read-only") }).status, 405)
        T.eq(call(conf(), "GET", "temporal/entities",
            { opa = denied_by(503, "the history is not available for this dataset") }).status, 503)
        local res = call(conf(), "POST", "subscriptions", { body = '{"entities":[{"type":'
            .. '"ParkingSpot"}],' .. NOTI .. '}',
            opa = denied_by(403, "subscriptions are not enabled for this API") })
        T.eq(res.status, 403)
        T.ok(res.body:find("subscriptions are not enabled", 1, true))
        T.eq(#calls, 0)
    end)

    T.test("handlers: fail closed when OPA cannot be asked or sends no decision", function()
        for _, answer in ipairs({ function() return nil end, function() return {} end,
                                  function() return { allow = "yes" } end }) do
            local res = call(conf(), "GET", "entities", { opa = answer })
            T.eq(res.status, 503)
            T.ok(res.body:find("authorization service is not available", 1, true))
            T.eq(#calls, 0)
        end
        -- without opa_url
        local res = call(conf({ opa_url = false }), "GET", "entities")
        T.eq(res.status, 503)
        T.eq(#opa_inputs, 0)
    end)

    T.test("handlers: form errors are answered before OPA is asked", function()
        T.eq(call(conf(), "GET", "entities", { args = { idPattern = "^x|y" } }).status, 400)
        T.eq(#opa_inputs, 0)
        T.eq(call(conf(), "POST", "entities", { body = "{" }).status, 400)
        T.eq(#opa_inputs, 0)
    end)

    T.test("handlers: no denial is logged with the user ID or query values (R-21)", function()
        call(conf(), "GET", "entities", { headers = logged_in, args = { q = "a==\"q-secret\"" },
            opa = denied_by(400, "every entity ID must start with x") })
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
        T.eq(facts().context_id, CTX_ID, "OPA decides the context ID")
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
        local body = '[{"id":"' .. T.id("ParkingSpot:1") .. '","type":"ParkingSpot",'
            .. '"note":{"type":"Property","value":"' .. own .. ' ' .. foreign .. '"}}]'
        local res = call(conf(), "GET", "entities", {
            broker = function() return 200, body end,
            opa = function() return { allow = true, allowed_ids = { T.id("ParkingSpot:1") } } end })
        T.eq(res.status, 200)
        local v = T.json(res.body)[1].note.value
        T.eq(v, "http://api.localhost:9080/v1/datasets/" .. DS
            .. "/parking-api/ngsi-ld/v1/jsonldContexts/" .. CTX_ID .. " " .. foreign,
            "only the folder of this Dataset is rewritten")
    end)

    -- -------------------------------------------------------------------------------------------
    -- Rewrites and filters after the decision
    -- -------------------------------------------------------------------------------------------

    T.test("handlers: the response is filtered with the allowed IDs of OPA (H-1, AC-41)",
        function()
        local own, foreign = T.id("ParkingSpot:1"), T.id("ParkingSpot:2", OTHER)
        local body = '[{"id":"' .. own .. '","type":"ParkingSpot"},{"id":"' .. foreign
            .. '","type":"ParkingSpot"}]'
        local res = call(conf(), "GET", "entities", {
            broker = function() return 200, body end,
            opa = function(input)
                if input.ngsild.response then
                    T.eq(input.ngsild.response.ids, { own, foreign })
                    return { allow = true, allowed_ids = { own } }
                end
                return { allow = true }
            end })
        T.eq(res.status, 200)
        T.eq(T.json(res.body), T.json('[{"id":"' .. own .. '","type":"ParkingSpot"}]'))
        T.eq(#opa_inputs, 2, "a second decision for the response")
        T.eq(opa_inputs[2].ngsild.request.kind, "query_entities", "with the same facts")
        T.eq(calls[1].query.idPattern, "^urn:ngsi-ld:" .. DS .. ":.*", "query scoped")
    end)

    T.test("handlers: a response that cannot be checked is 502", function()
        local res = call(conf(), "GET", "entities", {
            broker = function() return 200, '[{"id":"x"}]' end,
            opa = function(input)
                if input.ngsild.response then
                    return nil
                end
                return { allow = true }
            end })
        T.eq(res.status, 502)
        res = call(conf(), "GET", "entities", {
            broker = function() return 200, "not json", { ["Content-Type"] = "text/plain" } end })
        T.eq(res.status, 502)
    end)

    T.test("handlers: batch entries that OPA denies are errors of the 207 result", function()
        local body = '[{"id":"' .. T.id("ParkingSpot:1") .. '","type":"ParkingSpot","status":"free"},'
            .. '{"id":"' .. T.id("ParkingSpot:2", OTHER) .. '","type":"ParkingSpot","status":"free"}]'
        local res = call(conf(), "POST", "entityOperations/create", { headers = logged_in,
            body = body,
            broker = function() return 201, '["' .. T.id("ParkingSpot:1") .. '"]' end,
            opa = function() return { allow = true, entries = { ["1"] = "foreign" } } end })
        T.eq(#facts().entities, 2)
        T.eq(res.status, 207)
        local r = T.json(res.body)
        T.eq(r.success, { T.id("ParkingSpot:1") })
        T.eq(r.errors[1].entityId, T.id("ParkingSpot:2", OTHER))
        T.eq(r.errors[1].error.detail, "foreign")
        T.eq(#calls, 1)
        T.eq(#T.json(calls[1].body), 1, "only the allowed entry goes to the broker")
    end)

    T.test("handlers: the lifetime of OPA caps an anonymous subscription (AC-31)", function()
        call(conf(), "POST", "subscriptions", {
            body = '{"entities":[{"type":"ParkingSpot"}],' .. NOTI
                .. ',"expiresAt":"2030-01-01T00:00:00Z"}',
            dns = { ["hooks.stadt-x.de"] = { "93.184.215.14" } },
            opa = function() return { allow = true, max_expires_at = 1760522400 + 3600 } end })
        local sent = T.json(req.sent_body)
        T.eq(sent.expiresAt, "2025-10-15T11:00:00Z")
        T.ok(sent.id:find(":anonymous:L1", 1, true))
        T.eq(sent.entities[1].idPattern, "^urn:ngsi-ld:" .. DS .. ":.*")
    end)

    T.test("handlers: the list has only the subscriptions that OPA shows (AC-26)", function()
        local other = rules.build_subscription_id(DS, "someone-else", "L2")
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

    T.test("handlers: /attributes?details=true has a limit of count queries (R-14)", function()
        local res = call(conf({ max_count_queries = 2 }), "GET", "attributes",
            { args = { details = "true" },
              broker = function() return 200, "[]", { ["NGSILD-Results-Count"] = "3",
                                                      ["Content-Type"] = "application/json" } end })
        T.eq(res.status, 400)
        T.eq(#calls, 2, "only the counts of the types")
        res = call(conf(), "GET", "attributes",
            { args = { details = "true" },
              broker = function() return 200, "[]", { ["NGSILD-Results-Count"] = "3",
                                                      ["Content-Type"] = "application/json" } end })
        T.eq(res.status, 200)
    end)

    T.test("handlers: switch off: the plugin enforces OPA without a broker call (AC-55)",
        function()
        -- the decision itself: Rego test_switch_off_blocks_create_and_patch
        local off = denied_by(403, "subscriptions are not enabled for this API")
        for _, c in ipairs({
            { "POST", "subscriptions", '{"type":"Subscription","entities":[{"type":"ParkingSpot"}],'
                .. NOTI .. '}' },
            { "PATCH", "subscriptions/" .. own_sub, '{"isActive":true}' },
        }) do
            local res = call(conf({ subscriptions_enabled = false }), c[1], c[2],
                { headers = logged_in, body = c[3], opa = off })
            T.eq(res.status, 403, c[1])
            T.eq(#calls, 0)
            T.eq(opa_inputs[1].ngsild.config.subscriptions_enabled, false)
        end
    end)
end
