--
-- SPDX-License-Identifier: EUPL-1.2
-- Copyright (c) 2026 Civitas Connect e. V. and others.
--

-- Notification targets (AC-29, AC-30): the form of the URL (400) and the match against the
-- allowlist of the API (403). The portal checks the entries when the API is saved; the shared
-- vectors t/target-cases.json hold the targets.
return function(T)
    local rules = T.rules
    local ALLOW = { "https://*.stadt-x.de/" }

    local function allowed(uri, allowlist)
        local ok, st, reason = rules.check_target(uri, allowlist or ALLOW)
        if not ok then
            error("expected an allowed target: " .. tostring(uri) .. " (" .. tostring(st) .. " "
                .. tostring(reason) .. ")", 2)
        end
    end

    local function rejected(status, uri, allowlist)
        local ok, st, reason = rules.check_target(uri, allowlist or ALLOW)
        if ok or st ~= status then
            error("expected " .. status .. " for " .. tostring(uri) .. ", got " .. tostring(ok)
                .. " " .. tostring(st) .. " " .. tostring(reason), 2)
        end
    end

    T.test("target: a URL that an entry matches is allowed", function()
        allowed("https://hooks.stadt-x.de/notify")
        allowed("http://partner.example.org:8080/n?x=1", { "http://partner.example.org:8080/" })
        allowed("https://[2001:4860:4860::8888]/n", { "https://*" })
        allowed("https://a.de/x", { "https://b.de/", "https://a.de/" })
    end)

    T.test("target: a wrong form is 400 (regression H2, C1 chain)", function()
        rejected(400, "https://hooks.stadt-x.de@evil.example/")       -- user information
        rejected(400, "https://x@hooks.stadt-x.de/")
        rejected(400, "https://hooks.stadt-x.de%2eevil.example/")     -- encoded host
        rejected(400, "https://partner.example.org/api/../admin", { "https://partner.example.org/" })
        rejected(400, "https://partner.example.org/api/%2e%2e/admin", { "https://partner.example.org/" })
        rejected(400, "mqtt://hooks.stadt-x.de/")
        rejected(400, "ftp://hooks.stadt-x.de/")
        rejected(400, "hooks.stadt-x.de/")
        rejected(400, "https://hooks.stadt-x.de/a b")
        rejected(400, "https://*.stadt-x.de/")                        -- no wildcard in a target
        rejected(400, "https://a.stadt-x.de:99999/")
        rejected(400, "https://a.stadt-x.de/n#fragment")
        rejected(400, "https://a.stadt-x.de/\195\164")                -- non-ASCII
        rejected(400, nil)
    end)

    T.test("target: no entry matches, or no allowlist, is 403", function()
        rejected(403, "https://evil.example/")
        rejected(403, "https://hooks.stadt-x.de/", {})
        rejected(403, "https://hooks.stadt-x.de/", { "not an entry", "https://*x.stadt-x.de/" })
        rejected(403, "https://hooks..stadt-x.de/")                   -- '*' matches whole labels
    end)

    T.test("url parser: host, port, path", function()
        local u = rules.parse_url("https://Hooks.Stadt-X.de:8443/a/b?c#d")
        T.eq(u.host, "hooks.stadt-x.de")
        T.eq(u.port, 8443)
        T.eq(u.path, "/a/b")
        T.eq(rules.parse_url("https://a.de").path, "/")
        T.eq(rules.parse_url("https://a.de:99999/"), nil)
        T.eq(rules.parse_url("https://a.de:x/"), nil)
        T.eq(rules.parse_url("https://*.a.de/"), nil, "no wildcard without the option")
        T.eq(rules.parse_url("https://*.a.de/", true).host, "*.a.de")
    end)

    T.test("target: shared vectors (t/target-cases.json, G-14)", function()
        local f = assert(io.open("t/target-cases.json", "r"))
        local cases = T.json(f:read("*a"))
        f:close()
        T.ok(#cases.targets > 0)
        for _, c in ipairs(cases.targets) do
            local ok = rules.check_target(c.target, c.entries)
            T.eq(ok and true or false, c.allowed, c.target .. " with " .. T.show(c.entries))
        end
    end)
end
