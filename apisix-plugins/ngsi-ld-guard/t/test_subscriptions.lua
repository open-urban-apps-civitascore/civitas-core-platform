--
-- SPDX-License-Identifier: EUPL-1.2
-- Copyright (c) 2026 Civitas Connect e. V. and others.
--

-- Subscriptions (AC-24 to AC-32; regression H1 for subscription members).
return function(T)
    local rules, idx, DS = T.rules, T.idx, T.DS
    local NOW = 1760522400  -- 2025-10-15T10:00:00Z
    local OWNER = "5b0f3c1e-1111-4222-8333-444455556666"

    -- prepare_subscription checks the form, the @context and the notification target; OPA decides
    -- the owner of the ID and the lifetime (Rego test_create_*, test_anonymous_*);
    -- finish_subscription applies the decision.
    local function prep(body, opts)
        opts = opts or {}
        return rules.prepare_subscription(T.json(body), idx, {
            mode = opts.mode or "create",
            owner = opts.owner or OWNER,
            path_id = opts.path_id,
            local_id = "L1",
            allowlist = opts.allowlist or T.conf.notification_allowlist,
        })
    end

    -- prepare and apply an allowing decision (`decision` as OPA sends it).
    local function prep_finish(body, opts, decision)
        local b, facts = prep(body, opts)
        if not b then
            return nil, facts, select(3, prep(body, opts))
        end
        return rules.finish_subscription(b, facts, decision or { allow = true }), facts
    end

    local NOTI = '"notification":{"endpoint":{"uri":"https://hooks.stadt-x.de/n","accept":"application/json"}}'

    T.test("change of a subscription: description, active flag, expiry, watched attributes, "
        .. "target", function()
        local id = rules.build_subscription_id(OWNER, "L1")
        local patch = { mode = "patch", path_id = id }
        for _, body in ipairs({ '{"description":"d"}', '{"isActive":false}',
                                '{"expiresAt":"2030-01-01T00:00:00Z"}',
                                '{"watchedAttributes":["status"]}', '{' .. NOTI .. '}',
                                '{"id":"' .. id .. '","type":"Subscription","isActive":true}' }) do
            local b, st = prep(body, patch)
            T.ok(b, body .. " " .. tostring(st))
        end
        -- other members: a new subscription instead
        for _, m in ipairs({ '"entities":[{"type":"ParkingSpot"}]', '"q":"status==\\"free\\""',
                             '"geoQ":{}', '"throttling":5', '"subscriptionName":"n"',
                             '"notificationTrigger":["entityCreated"]' }) do
            local b, st, reason = prep('{' .. m .. '}', patch)
            T.denied(400, b, st, reason, m)
            T.ok(reason:find("create a new subscription", 1, true), reason)
        end
        -- the target of a change is checked like on create
        T.denied(403, prep('{"notification":{"endpoint":{"uri":"https://evil.example/n"}}}', patch))
    end)

    T.test("subscription id: owner and local ID", function()
        T.eq(rules.build_subscription_id(OWNER, "L1"),
            "urn:ngsi-ld:Subscription:" .. OWNER .. ":L1")
        T.ok(rules.valid_owner(OWNER, false))
        T.ok(rules.valid_owner("anonymous", true))
        T.ok(not rules.valid_owner("anonymous", false), "a user must not be named anonymous")
        T.ok(not rules.valid_owner("a:b", false), "no ':' in an owner")
    end)

    T.test("create: the plugin sets the ID with the owner (AC-24)", function()
        local b, f = prep_finish('{"type":"Subscription","entities":[{"type":"ParkingSpot"}],'
            .. NOTI .. '}')
        T.eq(b.id, "urn:ngsi-ld:Subscription:" .. OWNER .. ":L1")
        T.eq(f.id, b.id)
        T.eq(b.entities, { { type = "ParkingSpot" } }, "the selectors stay as sent")
    end)

    T.test("create: a client ID goes to OPA, which decides its owner (AC-24)", function()
        for _, id in ipairs({
            "urn:ngsi-ld:Subscription:" .. OWNER .. ":mine",
            "urn:ngsi-ld:Subscription:other-user:mine",
            "urn:ngsi-ld:Subscription:mine",
        }) do
            local b, f = prep('{"id":"' .. id .. '","entities":[{"type":"ParkingSpot"}],'
                .. NOTI .. '}')
            T.eq(b.id, id)
            T.eq(f.id, id)
        end
        T.denied(400, prep('{"id":5,"entities":[{"type":"ParkingSpot"}],' .. NOTI .. '}'))
    end)

    T.test("create: entity selectors go to the broker as sent; their form is checked (AC-28)",
        function()
        local b = prep_finish('{"entities":[{"type":"ParkingSpot","id":"' .. T.id("ParkingSpot:1")
            .. '"},{"type":"ParkingSpot","idPattern":"^urn:ngsi-ld:P.*"}],' .. NOTI .. '}')
        T.eq(b.entities[1].idPattern, nil)
        T.eq(b.entities[2].idPattern, "^urn:ngsi-ld:P.*")
        T.denied(400, prep('{"entities":[{"type":"W","ngsi-ld:id":"x"}],' .. NOTI .. '}'))
        T.denied(400, prep('{"entities":[{"type":"W","id":5}],' .. NOTI .. '}'))
        T.denied(400, prep('{"entities":[],' .. NOTI .. '}'))
    end)

    T.test("create: watchedAttributes alone are enough; one of the two is needed", function()
        local b = prep_finish('{"watchedAttributes":["status"],' .. NOTI .. '}')
        T.eq(b.entities, nil)
        T.denied(400, prep('{' .. NOTI .. '}'))
    end)

    T.test("create: the target must be in the allowlist of the API (AC-29, AC-30)", function()
        local function target(uri)
            return prep('{"entities":[{"type":"ParkingSpot"}],"notification":{"endpoint":'
                .. '{"uri":"' .. uri .. '"}}}')
        end
        local _, f = target("https://hooks.stadt-x.de/n")
        T.eq(f.target, "https://hooks.stadt-x.de/n")
        T.denied_m(403, "not in the allowlist", target("https://evil.example/"))
        T.denied_m(403, "not in the allowlist", target("http://localhost:8080/"))
        for _, uri in ipairs({ "ftp://a.stadt-x.de/", "https://user@a.stadt-x.de/",
                               "https://a.stadt-x.de/../x", "https://a.stadt-x.de/%2e%2e/",
                               "https://a.stadt-x.de:99999/", "not a url",
                               "https://a.stadt-x.de/n#f", "https://a.stadt-x.de/\195\164" }) do
            T.denied_m(400, uri, target(uri))
        end
        T.denied(400, prep('{"entities":[{"type":"ParkingSpot"}],"notification":{}}'))
        T.denied_m(403, "empty allowlist", prep('{"entities":[{"type":"ParkingSpot"}],' .. NOTI
            .. '}', { allowlist = {} }))
    end)

    T.test("create: compact members only; hidden endpoint forms blocked (regression H1)",
        function()
        local bad = {
            '{"entities":[{"type":"ParkingSpot"}],' .. NOTI
                .. ',"ngsi-ld:notification":{"endpoint":{"uri":"http://127.0.0.1/"}}}',
            '{"entities":[{"type":"ParkingSpot"}],' .. NOTI
                .. ',"https://uri.etsi.org/ngsi-ld/notification":{}}',
            '{"entities":[{"type":"ParkingSpot"}],"notification":{"endpoint":{"uri":'
                .. '"https://hooks.stadt-x.de/n","ngsi-ld:uri":"http://127.0.0.1/"}}}',
            '{"entities":[{"type":"ParkingSpot"}],"notification":{"ngsi-ld:endpoint":'
                .. '{"uri":"http://127.0.0.1/"},"endpoint":{"uri":"https://hooks.stadt-x.de/n"}}}',
            '{"entities":[{"type":"ParkingSpot"}],"notification":{"endpoint":{"uri":'
                .. '"https://hooks.stadt-x.de/n","url":"http://127.0.0.1/"}}}',
            '{"entities":[{"type":"ParkingSpot"}],' .. NOTI .. ',"@id":"x"}',
            '{"entities":[{"type":"ParkingSpot"}],' .. NOTI .. ',"datasetId":"x"}',
        }
        for _, b in ipairs(bad) do
            T.denied_m(400, b, prep(b))
        end
    end)

    T.test("create: receiverInfo passes; only @context documents of the Dataset", function()
        T.ok(prep('{"entities":[{"type":"ParkingSpot"}],"notification":{"endpoint":{"uri":'
            .. '"https://hooks.stadt-x.de/n","receiverInfo":[{"key":"X-Api","value":"1"}]}}}'))
        T.denied(400, prep('{"entities":[{"type":"ParkingSpot"}],' .. NOTI
            .. ',"civitasPausedByPlatform":true}'))
        T.denied(400, prep('{"entities":[{"type":"ParkingSpot"}],' .. NOTI
            .. ',"@context":"https://evil.example/d"}'))
        -- jsonldContext is checked by subscription_context
        local _, f = prep('{"entities":[{"type":"ParkingSpot"}],' .. NOTI
            .. ',"jsonldContext":"https://evil.example/c"}')
        T.eq(f.jsonld_context, "https://evil.example/c")
        T.denied(400, prep('{"entities":[{"type":"ParkingSpot"}],' .. NOTI
            .. ',"jsonldContext":5}'))
        local b = prep('{"entities":[{"type":"ParkingSpot"}],' .. NOTI .. ',"jsonldContext":'
            .. '"http://api.localhost:9080/v1/datasets/3f6c2a1e-0000-4000-8000-000000000001/parking-api/ngsi-ld/v1/jsonldContexts/urn:ds:parking:1.0.0:ParkingSpot"}')
        -- Q23: jsonldContext stays as the client sent it (the public URL).
        T.eq(b.jsonldContext, "http://api.localhost:9080/v1/datasets/3f6c2a1e-0000-4000-8000-000000000001/parking-api/ngsi-ld/v1/jsonldContexts/urn:ds:parking:1.0.0:ParkingSpot")
    end)

    T.test("context of a subscription: one document for request and notification (Q23)",
        function()
        local base = "http://api.localhost:9080/v1/datasets/" .. DS
        local SPOT_PUB = base .. "/parking-api/ngsi-ld/v1/jsonldContexts/urn:ds:parking:1.0.0:ParkingSpot"
        local SPOT_OTHER_SLUG = base .. "/other-api/ngsi-ld/v1/jsonldContexts/urn:ds:parking:1.0.0:ParkingSpot"
        local SPOT_INT = "http://civitas-ngsild-contexts:8080/3f6c2a1e-0000-4000-8000-000000000001/urn:ds:parking:1.0.0:ParkingSpot"
        local SITE_INT = "http://civitas-ngsild-contexts:8080/3f6c2a1e-0000-4000-8000-000000000001/urn:ds:site:1.0.0:ParkingSite"
        local SITE_PUB = base .. "/parking-api/ngsi-ld/v1/jsonldContexts/urn:ds:site:1.0.0:ParkingSite"
        local CORE = rules.CORE_CONTEXT
        local function ctx_of(json, link, mode, stored)
            local body = T.json(json)
            local link_url, st, reason = rules.subscription_context(body, idx, link,
                "parking-api", mode or "create", stored)
            return body, link_url, st, reason
        end

        -- 1. client jsonldContext (public): Link = internal form; no body @context
        local b, l = ctx_of('{"jsonldContext":"' .. SPOT_PUB .. '","@context":"' .. SPOT_PUB .. '"}')
        T.eq(b.jsonldContext, SPOT_PUB)
        T.eq(l, SPOT_INT)
        T.eq(b["@context"], nil)
        -- the public URL below another named API of the dataset: rebuilt below the named API of the
        -- request, the client string never goes to the broker (X-2)
        b, l = ctx_of('{"jsonldContext":"' .. SPOT_OTHER_SLUG .. '"}')
        T.eq(b.jsonldContext, SPOT_PUB)
        T.eq(l, SPOT_INT)
        -- blocked: a slug that is no slug of a named API (Link header injection in notifications)
        for _, bad in ipairs({ 'x>, <https:evil.example', 'x>; rel=preload', 'a b', 'a"b', '..',
            '%2e%2e', 'Parking-Api', '-api', 'api-', string.rep('a', 33) }) do
            local url = base .. "/" .. bad .. "/ngsi-ld/v1/jsonldContexts/urn:ds:parking:1.0.0:ParkingSpot"
            T.eq(rules.context_internal(idx, url), nil, bad)
            local _, st = rules.subscription_context({ jsonldContext = url }, idx, nil,
                "parking-api", "create")
            T.eq(st, 400, bad)
        end
        T.eq(rules.context_internal(idx, base .. "/" .. string.rep('a', 32)
            .. "/ngsi-ld/v1/jsonldContexts/urn:ds:parking:1.0.0:ParkingSpot"), SPOT_INT)
        -- internal form from the client: becomes the public form (no internal URL to the client)
        b, l = ctx_of('{"jsonldContext":"' .. SPOT_INT .. '"}', SPOT_INT)
        T.eq(b.jsonldContext, SPOT_PUB)
        T.eq(l, SPOT_INT)
        -- blocked: request context and jsonldContext differ (Link or body)
        T.denied(400, select(2, ctx_of('{"jsonldContext":"' .. SPOT_PUB .. '"}', SITE_INT)))
        T.denied(400, select(2, ctx_of('{"jsonldContext":"' .. SITE_PUB .. '","@context":["'
            .. SPOT_PUB .. '","' .. CORE .. '"]}')))
        T.denied(400, select(2, ctx_of('{"jsonldContext":"' .. CORE .. '"}', SPOT_INT)))
        -- blocked: two entity type contexts in one request
        T.denied(400, select(2, ctx_of('{"@context":["' .. SPOT_PUB .. '","' .. SITE_PUB .. '"]}')))

        -- 2. the one type context of the request; the core context next to it is allowed
        b, l = ctx_of('{"@context":["' .. SITE_PUB .. '","' .. CORE .. '"]}')
        T.eq(b.jsonldContext, SITE_PUB)
        T.eq(l, SITE_INT)
        b, l = ctx_of('{}', SITE_INT)
        T.eq(b.jsonldContext, SITE_PUB)
        T.eq(l, SITE_INT)

        -- 3. create: the type of the selectors when it is exactly one type of the dataset
        b, l = ctx_of('{"entities":[{"type":"ParkingSpot"},{"type":"ParkingSpot","id":"x"}]}')
        T.eq(b.jsonldContext, SPOT_PUB)
        T.eq(l, SPOT_INT)
        -- blocked: selectors of several types, or of a type that is not the type of the context
        -- (the broker would expand the type into another IRI: the subscription never matches)
        T.denied(400, select(2, ctx_of('{"entities":[{"type":"ParkingSpot"},{"type":"ParkingSite"}]}')))
        T.denied(400, select(2, ctx_of('{"entities":[{"type":"Unknown"}]}')))
        T.denied(400, select(2, ctx_of('{"jsonldContext":"' .. SPOT_PUB .. '","entities":[{"type":"ParkingSite"}]}')))
        -- allowed: selectors without type (id or idPattern only) and watchedAttributes only
        b, l = ctx_of('{"jsonldContext":"' .. SPOT_PUB .. '","entities":[{"idPattern":".*"}]}')
        T.eq(l, SPOT_INT)
        -- patch: the stored jsonldContext goes as Link, the body keeps no context member (the
        -- broker rejects jsonldContext in a change); the broker returns the stored selectors
        -- expanded, so they are not compared
        local stored = { jsonldContext = SPOT_PUB,
                         entities = { { type = "urn:ds:parking#ParkingSpot" } } }
        b, l = ctx_of('{"isActive":false}', nil, "patch", stored)
        T.eq(b.jsonldContext, nil)
        T.eq(l, SPOT_INT)
        -- the same context may be repeated in any accepted form
        for _, same in ipairs({ '{"jsonldContext":"' .. SPOT_PUB .. '"}',
                                '{"jsonldContext":"' .. SPOT_OTHER_SLUG .. '"}',
                                '{"@context":["' .. SPOT_PUB .. '","' .. CORE .. '"]}' }) do
            b, l = ctx_of(same, nil, "patch", stored)
            T.eq(l, SPOT_INT, same)
            T.eq(b.jsonldContext, nil, same)
            T.eq(b["@context"], nil, same)
        end
        b, l = ctx_of('{"description":"x"}', SPOT_INT, "patch", stored)
        T.eq(l, SPOT_INT)
        -- blocked: another context, in the body or as Link
        T.denied(400, select(2, ctx_of('{"jsonldContext":"' .. SITE_PUB .. '"}', nil, "patch", stored)))
        T.denied(400, select(2, ctx_of('{"@context":"' .. SITE_PUB .. '"}', nil, "patch", stored)))
        T.denied(400, select(2, ctx_of('{}', SITE_INT, "patch", stored)))
        T.denied(400, select(2, ctx_of('{"jsonldContext":"https://example.org/c"}', nil, "patch",
            stored)))
        -- patch: a subscription with the core context keeps it, without Link
        b, l = ctx_of('{"isActive":false}', nil, "patch", { jsonldContext = CORE })
        T.eq(b.jsonldContext, nil)
        T.eq(l, false)
        -- blocked: a stored context that is no context of the dataset any more (a new Data
        -- structure version gives the entity type a new context ID)
        local old = base .. "/parking-api/ngsi-ld/v1/jsonldContexts/urn:ds:parking:0.9.0:ParkingSpot"
        local _, _, st, reason = ctx_of('{"isActive":false}', nil, "patch", { jsonldContext = old })
        T.eq(st, 400)
        T.ok(reason and reason:find("create a new subscription", 1, true), reason)
        T.denied(400, select(2, ctx_of('{}', nil, "patch", {})))

        -- 4. core context: jsonldContext is the public core URL, no Link header
        b, l = ctx_of('{"jsonldContext":"' .. CORE .. '","@context":"' .. CORE .. '"}')
        T.eq(b.jsonldContext, CORE)
        T.eq(l, false)
        T.eq(b["@context"], nil)
    end)

    T.test("anonymous: expiresAt missing or too late is capped (AC-31)", function()
        -- OPA sends max_expires_at = now + anonymous_max_lifetime_seconds for anonymous clients
        -- (Rego test_anonymous_create_gets_maximum_lifetime)
        local d = { allow = true, max_expires_at = NOW + 3600 }
        local max = "2025-10-15T11:00:00Z"
        local anon = { owner = "anonymous" }
        local b = prep_finish('{"entities":[{"type":"ParkingSpot"}],' .. NOTI .. '}', anon, d)
        T.eq(b.expiresAt, max)
        T.ok(b.id:find(":anonymous:L1", 1, true))
        b = prep_finish('{"entities":[{"type":"ParkingSpot"}],' .. NOTI
            .. ',"expiresAt":"2030-01-01T00:00:00Z"}', anon, d)
        T.eq(b.expiresAt, max)
        b = prep_finish('{"entities":[{"type":"ParkingSpot"}],' .. NOTI
            .. ',"expiresAt":"2025-10-15T12:30:00+02:00"}', anon, d)
        T.eq(b.expiresAt, "2025-10-15T12:30:00+02:00", "earlier expiry is kept")
        T.denied(400, prep('{"entities":[{"type":"ParkingSpot"}],' .. NOTI
            .. ',"expiresAt":"tomorrow"}', anon))
        -- logged-in clients keep their expiry (no max_expires_at in the decision)
        b = prep_finish('{"entities":[{"type":"ParkingSpot"}],' .. NOTI
            .. ',"expiresAt":"2030-01-01T00:00:00Z"}')
        T.eq(b.expiresAt, "2030-01-01T00:00:00Z")
    end)

    T.test("patch: ID must stay, members and the target are checked", function()
        local id = rules.build_subscription_id(OWNER, "L1")
        local patch = { mode = "patch", path_id = id }
        T.ok(prep('{"isActive":false}', patch))
        T.ok(prep('{"notification":{"endpoint":{"uri":"https://x.stadt-x.de/"}}}', patch))
        T.denied(400, prep('{"id":"' .. rules.build_subscription_id("x", "L1") .. '"}', patch))
        T.denied(403, prep('{"notification":{"endpoint":{"uri":"http://[::1]/"}}}', patch))
        local _, f = prep('{"notification":{"endpoint":{"uri":"https://x.stadt-x.de/a"}}}', patch)
        T.eq(f.target, "https://x.stadt-x.de/a")
        T.eq(f.id, nil, "a PATCH has no new ID")
        T.ok(prep('{"notification":{"endpoint":{"uri":"https://x.stadt-x.de/",'
            .. '"receiverInfo":[{"key":"X-Other","value":"false"}]}}}', patch))
    end)

    T.test("timeInterval subscriptions are rejected on create and PATCH", function()
        T.denied_m(400, "timeInterval", prep('{"entities":[{"type":"ParkingSpot"}],' .. NOTI
            .. ',"timeInterval":60}'))
        T.denied_m(400, "timeInterval", prep('{"timeInterval":60}',
            { mode = "patch", path_id = rules.build_subscription_id(OWNER, "L1") }))
    end)

    T.test("list: the plugin keeps the subscriptions that OPA allowed (AC-26)", function()
        local function list()
            return T.json('[{"id":"' .. rules.build_subscription_id(OWNER, "1")
                .. '","notification":{"endpoint":{"uri":"https://a.stadt-x.de/"}}},{"id":"'
                .. rules.build_subscription_id("other", "2") .. '"},{"id":"'
                .. rules.build_subscription_id("anonymous", "3") .. '"},{"id":"urn:x"},{"x":1}]')
        end
        T.eq(rules.subscription_ids(list()), {
            rules.build_subscription_id(OWNER, "1"), rules.build_subscription_id("other", "2"),
            rules.build_subscription_id("anonymous", "3"), "urn:x" })
        -- visible_subscriptions of OPA (Rego test_response_subscriptions_of_owner_only)
        local own = rules.keep_subscriptions(list(), { rules.build_subscription_id(OWNER, "1") })
        T.eq(#own, 1)
        T.eq(own[1].id, rules.build_subscription_id(OWNER, "1"))
        local out = rules.new_array()
        rules.keep_subscriptions(list(), { rules.build_subscription_id("other", "2") }, out)
        rules.keep_subscriptions(list(), { rules.build_subscription_id("anonymous", "3") }, out)
        T.eq(#out, 2, "pages are added to one list")
        T.eq(T.cjson.encode(rules.keep_subscriptions(list(), nil)), "[]")
    end)

    T.test("list: pagination in the plugin", function()
        local l = { 1, 2, 3, 4, 5 }
        local page, total = rules.paginate(l, { limit = "2", offset = "1" })
        T.eq(page, { 2, 3 })
        T.eq(total, 5)
        page = rules.paginate(l, {})
        T.eq(#page, 5)
        T.eq(T.cjson.encode((rules.paginate(l, { offset = "9" }))), "[]")
        T.denied(400, rules.paginate(l, { limit = "1001" }, 1000))
        T.denied(400, rules.paginate(l, { offset = "-1" }))
    end)

    T.test("time: ISO 8601 parse and format", function()
        T.eq(rules.parse_datetime("1970-01-01T00:00:00Z"), 0)
        T.eq(rules.parse_datetime("2025-10-15T10:00:00Z"), NOW)
        T.eq(rules.parse_datetime("2025-10-15T12:00:00.500+02:00"), NOW + 0.5)
        T.eq(rules.parse_datetime("2025-10-15"), nil)
        T.eq(rules.format_datetime(NOW), "2025-10-15T10:00:00Z")
    end)
end
