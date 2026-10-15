--
-- SPDX-License-Identifier: EUPL-1.2
-- Copyright (c) 2026 Civitas Connect e. V. and others.
--

-- Notification targets: allowlist and private ranges (AC-29, AC-30; regression H2, C1 chain).
return function(T)
    local rules = T.rules
    local list = { "https://*.stadt-x.de/" }
    local any = { "http://*", "https://*" }

    local function allowed(uri, al)
        local ok, st, reason = rules.check_notification_target(uri, al or list)
        if not ok then
            error("expected allowed: " .. uri .. " (" .. tostring(st) .. " " .. tostring(reason)
                .. ")", 2)
        end
    end

    local function blocked(uri, al)
        local ok, st, reason = rules.check_notification_target(uri, al or list)
        if ok or st ~= 403 then
            error("expected 403 for " .. uri .. ", got " .. tostring(ok) .. " " .. tostring(st)
                .. " " .. tostring(reason), 2)
        end
    end

    T.test("allowlist: matching targets are allowed", function()
        allowed("https://hooks.stadt-x.de/notify")
        allowed("https://a.b.stadt-x.de/")
        allowed("https://HOOKS.Stadt-X.de:443/n?x=1")
        allowed("https://partner.example.org/api/v1/notify", { "https://partner.example.org/api/" })
        allowed("https://partner.example.org/api", { "https://partner.example.org/api" })
        allowed("http://partner.example.org:8080/n", { "http://partner.example.org:8080/" })
        allowed("https://8.8.8.8/n", { "https://8.8.8.8/" })
        allowed("https://[2001:4860:4860::8888]/n", any)
    end)

    T.test("allowlist: other targets are blocked (AC-29)", function()
        blocked("https://stadt-x.de/")
        blocked("https://evil.example/")
        blocked("https://hooks.stadt-x.de.evil.example/")
        blocked("https://evil.example/.stadt-x.de/")
        blocked("http://hooks.stadt-x.de/")                       -- http with https entry
        blocked("https://hooks.stadt-x.de:8443/")                 -- port not in the entry
        blocked("https://hooks.stadt-x.de@evil.example/")         -- user information
        blocked("https://x@hooks.stadt-x.de/")
        blocked("https://hooks.stadt-x.de%2eevil.example/")
        blocked("https://partner.example.org/apix", { "https://partner.example.org/api" })
        blocked("https://partner.example.org/other", { "https://partner.example.org/api/" })
        blocked("https://partner.example.org/api/../admin", { "https://partner.example.org/api/" })
        blocked("https://partner.example.org/api/%2e%2e/admin",
            { "https://partner.example.org/api/" })
        blocked("mqtt://hooks.stadt-x.de/", { "mqtt://*.stadt-x.de/" })
        blocked("ftp://hooks.stadt-x.de/")
        blocked("hooks.stadt-x.de/")
        blocked("https://hooks.stadt-x.de/a b")
        blocked(nil)
        blocked("https://hooks.stadt-x.de/", {})                  -- empty allowlist
    end)

    T.test("private: loopback and .localhost are blocked even when allowlisted (AC-30)", function()
        local local_list = { "http://*.localhost", "http://localhost:8080/" }
        blocked("http://localhost:8080/", local_list)
        blocked("http://gateway.localhost/", local_list)
        blocked("http://localhost./", any)
        blocked("http://LOCALHOST/", any)
    end)

    T.test("private: IPv4 literals in private, loopback, link-local and CGNAT ranges", function()
        for _, h in ipairs({ "127.0.0.1", "127.1.2.3", "10.1.2.3", "172.16.0.1", "172.31.255.255",
                             "192.168.1.1", "169.254.169.254", "100.64.0.1", "0.0.0.0",
                             "224.0.0.1", "255.255.255.255", "198.18.0.1" }) do
            blocked("http://" .. h .. "/", any)
        end
        allowed("http://172.32.0.1/", any)
        allowed("http://100.128.0.1/", any)
    end)

    T.test("private: decimal, hex, octal and short IPv4 forms are blocked", function()
        for _, h in ipairs({ "2130706433", "0x7f000001", "0177.0.0.1", "127.1", "0x7f.0.0.1",
                             "017700000001", "1.2.3.04", "10.0.0.256" }) do
            blocked("http://" .. h .. "/", any)
        end
    end)

    T.test("private: IPv6 loopback, mapped, link-local, unique local", function()
        for _, h in ipairs({ "[::1]", "[::]", "[0:0:0:0:0:0:0:1]", "[::ffff:127.0.0.1]",
                             "[::ffff:7f00:1]", "[::127.0.0.1]", "[fe80::1]", "[fd00::1]",
                             "[fc00::1]", "[ff02::1]", "[64:ff9b::7f00:1]", "[2002:7f00:1::]",
                             "[fe80::1%25eth0]", "[::1]:8080", "[zz::1]", "[1:2:3:4:5:6:7:8:9]" }) do
            blocked("http://" .. h .. "/", any)
        end
    end)

    T.test("private: cluster and single-label names are blocked", function()
        for _, h in ipairs({ "civitas-scorpio", "civitas-scorpio:9090", "kubernetes.default.svc",
                             "scorpio.ns.svc.cluster.local", "x.cluster.local",
                             "metadata.google.internal", "host.docker.internal",
                             "printer.local", "a..b.de" }) do
            blocked("http://" .. h .. "/", any)
        end
    end)

    T.test("wildcard: '*' matches one or more whole labels only (E5, F-8)", function()
        allowed("https://a.allowed.example.com/", { "https://*.allowed.example.com/" })
        allowed("https://a.b.allowed.example.com/", { "https://*.allowed.example.com/" })
        allowed("https://hooks.a.example.com/", { "https://hooks.*.example.com/" })
        blocked("https://evilallowed.example.com/", { "https://*allowed.example.com/" })
        blocked("https://x.allowed.example.com/", { "https://*allowed.example.com/" })
        blocked("https://evilallowed.example.com/", { "https://*.allowed.example.com/" })
        blocked("https://allowed.example.com/", { "https://*.allowed.example.com/" })
        blocked("https://a-hooks.example.com/", { "https://*-hooks.example.com/" })
        blocked("https://hooks.example.com/", { "https://hooks.*.example.com/" })
        blocked("https://hooks.ab.example.com/", { "https://hooks.a*.example.com/" })
    end)

    T.test("allowlist entry: invalid entries are rejected (E5, contract section 10)", function()
        T.ok(rules.parse_allowlist_entry("https://*.stadt-x.de/"))
        T.ok(rules.parse_allowlist_entry("https://*"))
        T.ok(rules.parse_allowlist_entry("http://partner.example.org:8080/api/"))
        for _, e in ipairs({ "https://*allowed.example.com/", "https://a*.example.com/",
                             "https://**.example.com/", "https://*..example.com/",
                             "https://.example.com/", "https://a.de:0/", "https://a.de:99999/",
                             "https://a.de/x/../y", "https://a.de/%2e%2e/y", "https://a.de/a\\b",
                             "ftp://a.de/", "https://u@a.de/" }) do
            T.ok(not rules.parse_allowlist_entry(e), e)
        end
    end)

    -- Fake DNS: the plugin passes the real lookup (resty.dns.resolver) as `resolve`.
    local dns = {
        ["kubernetes.default"] = { "10.96.0.1" },
        ["10.0.0.5.nip.io"] = { "10.0.0.5" },
        ["hooks.stadt-x.de"] = { "93.184.215.14", "2606:2800:21f:cb07:6820:80da:af6b:8b2c" },
        ["mixed.stadt-x.de"] = { "93.184.215.14", "192.168.1.10" },
        ["v6.stadt-x.de"] = { "fd00:0:0:0:0:0:0:1" },
        ["mapped.stadt-x.de"] = { "0:0:0:0:0:ffff:7f00:1" },
        ["garbage.stadt-x.de"] = { "not-an-ip" },
        ["empty.stadt-x.de"] = {},
    }
    local function resolve(host)
        if host == "timeout.stadt-x.de" then
            return nil, "timeout"
        end
        if host == "boom.stadt-x.de" then
            error("resolver crashed")
        end
        local a = dns[host]
        if not a then
            return nil, "not found"
        end
        return a
    end
    local wide = { "https://*" }

    local function allowed_dns(uri, al)
        local ok, st, reason = rules.check_notification_target(uri, al or list, resolve)
        if not ok then
            error("expected allowed: " .. uri .. " (" .. tostring(st) .. " " .. tostring(reason)
                .. ")", 2)
        end
    end

    local function blocked_dns(uri, al)
        local ok, st, reason = rules.check_notification_target(uri, al or list, resolve)
        if ok or st ~= 403 then
            error("expected 403 for " .. uri .. ", got " .. tostring(ok) .. " " .. tostring(st)
                .. " " .. tostring(reason), 2)
        end
    end

    T.test("dns: names that resolve to private or cluster addresses are blocked (E2, AC-30)",
        function()
        blocked_dns("https://kubernetes.default/", wide)
        blocked_dns("https://10.0.0.5.nip.io/", { "https://*.nip.io/" })
        blocked_dns("https://mixed.stadt-x.de/")
        blocked_dns("https://v6.stadt-x.de/")
        blocked_dns("https://mapped.stadt-x.de/")
        blocked_dns("https://garbage.stadt-x.de/")
    end)

    T.test("dns: public answers are allowed; no answer or an error is blocked (fail closed)",
        function()
        allowed_dns("https://hooks.stadt-x.de/n")
        allowed_dns("https://8.8.8.8/n", { "https://8.8.8.8/" })    -- IP literal: no lookup
        blocked_dns("https://nxdomain.stadt-x.de/")
        blocked_dns("https://empty.stadt-x.de/")
        blocked_dns("https://timeout.stadt-x.de/")
        blocked_dns("https://boom.stadt-x.de/")
        -- without a resolver (resolve_targets=false) only the name rules apply
        T.ok(rules.check_notification_target("https://nxdomain.stadt-x.de/", list))
    end)

    T.test("dns: resolved address check", function()
        T.ok(rules.address_is_blocked("10.96.0.1"))
        T.ok(rules.address_is_blocked("100.64.1.1"))
        T.ok(rules.address_is_blocked("0:0:0:0:0:0:0:1"))
        T.ok(rules.address_is_blocked("FE80:0:0:0:0:0:0:1"))
        T.ok(rules.address_is_blocked(nil))
        T.ok(not rules.address_is_blocked("93.184.215.14"))
        T.ok(not rules.address_is_blocked("2a00:1450:4001:0:0:0:0:200e"))
    end)

    T.test("url parser: host, port, path", function()
        local u = rules.parse_url("https://Hooks.Stadt-X.de:8443/a/b?c#d")
        T.eq(u.host, "hooks.stadt-x.de")
        T.eq(u.port, 8443)
        T.eq(u.path, "/a/b")
        T.eq(rules.parse_url("https://a.de").path, "/")
        T.eq(rules.parse_url("https://a.de:99999/"), nil)
        T.eq(rules.parse_url("https://a.de:x/"), nil)
    end)

    T.test("private ranges: IPv4-translated ::ffff:0:0/96 (SIIT) is blocked (G-9)", function()
        T.ok(rules.address_is_blocked("::ffff:0:a00:1"))
        T.ok(rules.address_is_blocked("::ffff:0:10.0.0.1"))
        T.ok(rules.address_is_blocked("0:0:0:0:ffff:0:5db8:d70e"), "also a public IPv4 address")
        T.ok(rules.host_is_forbidden("[::ffff:0:127.0.0.1]"))
        T.ok(not rules.address_is_blocked("0:0:0:1:ffff:0:5db8:d70e"))
    end)
end
