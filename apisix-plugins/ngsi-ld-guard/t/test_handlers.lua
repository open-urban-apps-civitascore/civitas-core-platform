--
-- SPDX-License-Identifier: EUPL-1.2
-- Copyright (c) 2026 Civitas Connect e. V. and others.
--

-- The handlers of the plugin (ngsi-ld-guard.lua) with stubs for apisix.core, resty.http and ngx:
-- the switch "Enable subscriptions" (R-43, AC-55; X-3). The broker answers every call with 200
-- and an empty list; the tests check only whether the switch blocks the request.
return function(T)
    local cjson, rules, DS = T.cjson, T.rules, T.DS
    local OWNER = "5b0f3c1e-1111-4222-8333-444455556666"
    local OFF_REASON = "subscriptions are not enabled for this API"

    local req, out, broker_calls

    local core_stub = {
        log = { warn = function() end, error = function() end },
        json = { encode = function(v) return cjson.encode(v) end },
        schema = { check = function() return true end },
        table = { deepcopy = function(t) return t end },
        request = {
            set_header = function(_, k, v) req.headers[k] = v end,
            header = function(_, k) return req.headers[k] end,
            headers = function() return req.headers end,
            get_uri_args = function() return {} end,
            set_uri_args = function() end,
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
            return {
                set_timeout = function() end,
                parse_uri = function(_, url)
                    local scheme, host, rest = url:match("^(https?)://([^/]+)(.*)$")
                    return { scheme, host, 80, rest }
                end,
                connect = function() return true end,
                request = function(_, params)
                    broker_calls[#broker_calls + 1] = params
                    local sent = false
                    return {
                        status = 200,
                        headers = { ["Content-Type"] = "application/json" },
                        body_reader = function()
                            if sent then
                                return nil
                            end
                            sent = true
                            return "[]"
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
    local saved = {}
    for _, name in ipairs({ "apisix.core", "resty.http", "resty.lrucache", "resty.jit-uuid",
                            "apisix.plugins.ngsi-ld-guard" }) do
        saved[name] = package.loaded[name]
    end
    local saved_ngx = rawget(_G, "ngx")
    package.loaded["apisix.core"] = core_stub
    package.loaded["resty.http"] = http_stub
    package.loaded["resty.lrucache"] = { new = function() return { get = function() end,
                                                                   set = function() end } end }
    package.loaded["resty.jit-uuid"] = { generate_v4 = function() return "L1" end }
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

    local function conf(enabled)
        local c = {}
        for k, v in pairs(T.conf) do
            c[k] = v
        end
        c.subscriptions_enabled = enabled
        c.max_body_bytes = 1048576
        return c
    end
    local conf_on, conf_off = conf(true), conf(false)

    local function call(c, method, path, opts)
        opts = opts or {}
        local headers = {}
        for k, v in pairs(opts.headers or {}) do
            headers[k] = v
        end
        req = { method = method, headers = headers, body = opts.body }
        out, broker_calls = {}, {}
        local ctx = { var = { uri = "/v1/datasets/" .. DS .. "/parking-api/ngsi-ld/v1/" .. path } }
        plugin.access(c, ctx)
        return out
    end

    local function blocked_by_switch(res)
        return res.status == 403 and type(res.body) == "string"
            and res.body:find(OFF_REASON, 1, true) ~= nil
    end

    local own = rules.build_subscription_id(DS, OWNER, "L1")
    local logged_in = { ["X-Userinfo"] = "OWNER" }
    local NOTI = '"notification":{"endpoint":{"uri":"https://hooks.stadt-x.de/n",'
        .. '"accept":"application/json"}}'

    T.test("handlers: switch off blocks create and PATCH, logged in and anonymous (AC-55)",
        function()
        local body = '{"type":"Subscription","entities":[{"type":"ParkingSpot"}],' .. NOTI .. '}'
        local res = call(conf_off, "POST", "subscriptions", { body = body })
        T.ok(blocked_by_switch(res), "anonymous create: " .. T.show(res))
        res = call(conf_off, "POST", "subscriptions", { body = body, headers = logged_in })
        T.ok(blocked_by_switch(res), "logged-in create: " .. T.show(res))
        res = call(conf_off, "PATCH", "subscriptions/" .. own,
            { body = '{"isActive":true}', headers = logged_in })
        T.ok(blocked_by_switch(res), "PATCH: " .. T.show(res))
        T.eq(#broker_calls, 0, "no broker call when the switch is off")
        -- a missing key is off (schema default false)
        local missing = conf(nil)
        res = call(missing, "POST", "subscriptions", { body = body, headers = logged_in })
        T.ok(blocked_by_switch(res), "no key: " .. T.show(res))
    end)

    T.test("handlers: switch off allows GET, list and DELETE of own subscriptions (AC-55)",
        function()
        for _, c in ipairs({
            { "GET", "subscriptions/" .. own },
            { "DELETE", "subscriptions/" .. own },
            { "GET", "subscriptions" },
        }) do
            local res = call(conf_off, c[1], c[2], { headers = logged_in })
            T.ok(not blocked_by_switch(res), c[1] .. " " .. c[2] .. ": " .. T.show(res))
            T.ok(#broker_calls > 0, c[1] .. " " .. c[2] .. " reaches the broker")
        end
    end)

    T.test("handlers: switch on lets create and PATCH pass the gate (AC-55)", function()
        -- The requests stop at a later check (no body), not at the switch.
        local res = call(conf_on, "POST", "subscriptions", { headers = logged_in })
        T.ok(not blocked_by_switch(res), "create: " .. T.show(res))
        T.eq(res.status, 400)
        res = call(conf_on, "PATCH", "subscriptions/" .. own, { headers = logged_in })
        T.ok(not blocked_by_switch(res), "PATCH: " .. T.show(res))
        T.eq(res.status, 400)
    end)
end
