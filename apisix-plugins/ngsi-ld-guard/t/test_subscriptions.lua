--
-- SPDX-License-Identifier: EUPL-1.2
-- Copyright (c) 2026 Civitas Connect e. V. and others.
--

-- Subscriptions (AC-24 to AC-32; regression H1 for subscription members).
return function(T)
    local rules, idx, DS, OTHER = T.rules, T.idx, T.DS, T.OTHER
    local NOW = 1760522400  -- 2025-10-15T10:00:00Z
    local OWNER = "5b0f3c1e-1111-4222-8333-444455556666"

    -- D10: prepare_subscription checks the form and returns the facts for OPA; OPA decides the
    -- ID, the selectors, the contexts, the target and the lifetime (Rego test_create_*,
    -- test_target_*, test_jsonld_context); finish_subscription applies the decision.
    local function prep(body, opts)
        opts = opts or {}
        return rules.prepare_subscription(T.json(body), idx, {
            mode = opts.mode or "create",
            owner = opts.owner or OWNER,
            path_id = opts.path_id,
            local_id = "L1",
        })
    end

    -- prepare and apply an allowing decision (`decision` as OPA sends it).
    local function prep_finish(body, opts, decision)
        local b, facts = prep(body, opts)
        if not b then
            return nil, facts, select(3, prep(body, opts))
        end
        local out, st, r = rules.finish_subscription(b, idx, facts, decision or { allow = true })
        if not out then
            return nil, st, r
        end
        return out, facts
    end

    local NOTI = '"notification":{"endpoint":{"uri":"https://hooks.stadt-x.de/n","accept":"application/json"}}'

    T.test("subscription id: build and parse", function()
        local id = rules.build_subscription_id(DS, OWNER, "L1")
        T.eq(id, "urn:ngsi-ld:Subscription:" .. DS .. ":" .. OWNER .. ":L1")
        local ds, owner, l = rules.parse_subscription_id(id)
        T.eq(ds, DS)
        T.eq(owner, OWNER)
        T.eq(l, "L1")
        T.eq(rules.parse_subscription_id("urn:ngsi-ld:Subscription:x"), nil)
    end)

    T.test("create: the plugin sets the ID with dataset and owner (AC-24)", function()
        local b, f = prep_finish('{"type":"Subscription","entities":[{"type":"ParkingSpot"}],'
            .. NOTI .. '}')
        T.eq(b.id, "urn:ngsi-ld:Subscription:" .. DS .. ":" .. OWNER .. ":L1")
        T.eq(f.id, b.id)
        T.eq(b.entities[1].idPattern, "^urn:ngsi-ld:" .. DS .. ":.*")
    end)

    T.test("create: a client ID is a fact; OPA decides it (AC-24)", function()
        for _, id in ipairs({
            "urn:ngsi-ld:Subscription:" .. DS .. ":" .. OWNER .. ":mine",
            "urn:ngsi-ld:Subscription:" .. DS .. ":other-user:mine",
            "urn:ngsi-ld:Subscription:mine",
        }) do
            local b, f = prep('{"id":"' .. id .. '","entities":[{"type":"ParkingSpot"}],'
                .. NOTI .. '}')
            T.eq(b.id, id)
            T.eq(f.id, id)
        end
        T.denied(400, prep('{"id":5,"entities":[{"type":"ParkingSpot"}],' .. NOTI .. '}'))
    end)

    T.test("create: selector facts, then the entities are limited to the dataset (AC-28)",
        function()
        local b, f = prep_finish('{"entities":[{"type":"ParkingSpot","id":"' .. T.id("ParkingSpot:1")
            .. '"},{"type":"ParkingSpot","idPattern":"^urn:ngsi-ld:' .. DS .. ':P.*"}],'
            .. NOTI .. '}')
        T.eq(b.entities[1].idPattern, nil)
        T.eq(b.entities[2].idPattern, "^urn:ngsi-ld:" .. DS .. ":(?:P.*)")
        T.eq(f.ids, { T.id("ParkingSpot:1") })
        T.eq(f.id_patterns, { "urn:ngsi-ld:" .. DS .. ":P" })
        local _
        _, f = prep('{"entities":[{"type":"W","id":"' .. T.id("W:1", OTHER) .. '"},'
            .. '{"type":"W","idPattern":".*"}],' .. NOTI .. '}')
        T.eq(f.ids, { T.id("W:1", OTHER) })
        T.eq(f.id_patterns, { "" })
        T.denied(400, prep('{"entities":[{"type":"W","idPattern":"^urn:ngsi-ld:' .. DS
            .. ':x|.*"}],' .. NOTI .. '}'))
        -- a pattern outside the Dataset is never wrapped (OPA denies it first)
        T.denied(400, prep_finish('{"entities":[{"type":"W","idPattern":".*"}],' .. NOTI .. '}'))
    end)

    T.test("create: watchedAttributes only gives one entry per type of the dataset", function()
        local b = prep_finish('{"watchedAttributes":["status"],' .. NOTI .. '}')
        T.eq(#b.entities, 2)
        T.eq(b.entities[1], { type = "ParkingSpot", idPattern = "^urn:ngsi-ld:" .. DS .. ":.*" })
        T.denied(400, prep('{' .. NOTI .. '}'))
    end)

    T.test("create: the target is a fact; its form is checked (AC-29, AC-30)", function()
        local _, f = prep('{"entities":[{"type":"ParkingSpot"}],"notification":{"endpoint":'
            .. '{"uri":"https://evil.example/"}}}')
        T.eq(f.target, "https://evil.example/")
        T.eq(f.parsed_target.host, "evil.example")
        _, f = prep('{"entities":[{"type":"ParkingSpot"}],"notification":{"endpoint":'
            .. '{"uri":"http://localhost:8080/"}}}')
        T.eq(f.target, "http://localhost:8080/")
        for _, uri in ipairs({ "ftp://a.stadt-x.de/", "https://user@a.stadt-x.de/",
                               "https://a.stadt-x.de/../x", "https://a.stadt-x.de/%2e%2e/",
                               "https://a.stadt-x.de:99999/", "not a url" }) do
            T.denied_m(403, uri, prep('{"entities":[{"type":"ParkingSpot"}],"notification":'
                .. '{"endpoint":{"uri":"' .. uri .. '"}}}'))
        end
        T.denied(400, prep('{"entities":[{"type":"ParkingSpot"}],"notification":{}}'))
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

    T.test("create: platform marker and notification join are blocked; contexts are facts",
        function()
        for _, key in ipairs({ "X-Civitas-Paused-By-Platform", "x-civitas-paused-by-platform",
                               " X-CIVITAS-PAUSED-BY-PLATFORM " }) do
            T.denied_m(400, key, prep('{"entities":[{"type":"ParkingSpot"}],"notification":'
                .. '{"endpoint":{"uri":"https://hooks.stadt-x.de/n","receiverInfo":['
                .. '{"key":"X-Api","value":"1"},{"key":"' .. key .. '","value":"true"}]}}}'))
        end
        T.ok(prep('{"entities":[{"type":"ParkingSpot"}],"notification":{"endpoint":{"uri":'
            .. '"https://hooks.stadt-x.de/n","receiverInfo":[{"key":"X-Api","value":"1"}]}}}'))
        T.denied(400, prep('{"entities":[{"type":"ParkingSpot"}],' .. NOTI
            .. ',"civitasPausedByPlatform":true}'))
        local _, f = prep('{"entities":[{"type":"ParkingSpot"}],' .. NOTI
            .. ',"jsonldContext":"https://evil.example/c","@context":"https://evil.example/d"}')
        T.eq(f.jsonld_context, "https://evil.example/c")
        T.eq(f.contexts, { "https://evil.example/d" })
        T.denied(400, prep('{"entities":[{"type":"ParkingSpot"}],' .. NOTI
            .. ',"jsonldContext":5}'))
        T.denied(400, prep('{"entities":[{"type":"ParkingSpot"}],"notification":{"join":"inline",'
            .. '"endpoint":{"uri":"https://hooks.stadt-x.de/n"}}}'))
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
        local CORE = T.conf.core_context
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
        -- patch: the stored jsonldContext; the stored selectors must fit
        local stored = { jsonldContext = SPOT_PUB, entities = { { type = "ParkingSpot" } } }
        b, l = ctx_of('{"expiresAt":"2030-01-01T00:00:00Z"}', nil, "patch", stored)
        T.eq(b.jsonldContext, SPOT_PUB)
        T.eq(l, SPOT_INT)
        T.denied(400, select(2, ctx_of('{"jsonldContext":"' .. SITE_PUB .. '"}', nil, "patch", stored)))
        b, l = ctx_of('{"jsonldContext":"' .. SITE_PUB .. '","entities":[{"type":"ParkingSite"}]}',
            nil, "patch", stored)
        T.eq(b.jsonldContext, SITE_PUB)
        T.eq(l, SITE_INT)
        -- patch: a stored value that is no context of the dataset (old broker URL) → core
        b, l = ctx_of('{}', nil, "patch", { jsonldContext = "http://localhost:9090/ngsi-ld/v1/jsonldContexts/x" })
        T.eq(b.jsonldContext, CORE)
        T.eq(l, false)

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

    T.test("patch: ID must stay, members are checked, the rest are facts", function()
        local id = rules.build_subscription_id(DS, OWNER, "L1")
        local patch = { mode = "patch", path_id = id }
        T.ok(prep('{"isActive":false}', patch))
        T.ok(prep('{"notification":{"endpoint":{"uri":"https://x.stadt-x.de/"}}}', patch))
        T.denied(400, prep('{"id":"' .. rules.build_subscription_id(DS, "x", "L1") .. '"}', patch))
        local _, f = prep('{"notification":{"endpoint":{"uri":"http://[::1]/"}}}', patch)
        T.eq(f.target, "http://[::1]/")
        T.eq(f.id, nil, "a PATCH has no new ID")
        T.denied(400, prep('{"notification":{"endpoint":{"uri":"https://x.stadt-x.de/",'
            .. '"receiverInfo":[{"key":"X-Civitas-Paused-By-Platform","value":"false"}]}}}', patch))
        T.ok(prep('{"notification":{"endpoint":{"uri":"https://x.stadt-x.de/",'
            .. '"receiverInfo":[{"key":"X-Other","value":"false"}]}}}', patch))
        _, f = prep('{"entities":[{"type":"W","idPattern":".*"}]}', patch)
        T.eq(f.id_patterns, { "" })
    end)

    T.test("list: the plugin keeps the subscriptions that OPA allowed (AC-26)", function()
        local function list()
            return T.json('[{"id":"' .. rules.build_subscription_id(DS, OWNER, "1")
                .. '","notification":{"endpoint":{"uri":"https://a.stadt-x.de/","receiverInfo":'
                .. '[{"key":"X-Civitas-Paused-By-Platform","value":"true"}]}}},{"id":"'
                .. rules.build_subscription_id(DS, "other", "2") .. '"},{"id":"'
                .. rules.build_subscription_id(DS, "anonymous", "3") .. '"},{"id":"'
                .. rules.build_subscription_id(OTHER, OWNER, "4") .. '"},{"id":"urn:x"},{"x":1}]')
        end
        T.eq(rules.subscription_ids(list()), {
            rules.build_subscription_id(DS, OWNER, "1"), rules.build_subscription_id(DS, "other", "2"),
            rules.build_subscription_id(DS, "anonymous", "3"),
            rules.build_subscription_id(OTHER, OWNER, "4"), "urn:x" })
        -- visible_subscriptions of OPA (Rego test_response_subscriptions_of_owner_only)
        local own = rules.keep_subscriptions(list(), { rules.build_subscription_id(DS, OWNER, "1") })
        T.eq(#own, 1)
        T.eq(own[1].notification.endpoint.receiverInfo, nil, "marker removed")
        local out = rules.new_array()
        rules.keep_subscriptions(list(), { rules.build_subscription_id(DS, "other", "2") }, out)
        rules.keep_subscriptions(list(), { rules.build_subscription_id(DS, "anonymous", "3") }, out)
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

    T.test("marker: pause entry removed from responses, other entries kept", function()
        local one = T.json('{"id":"x","notification":{"endpoint":{"uri":"https://a.stadt-x.de/",'
            .. '"receiverInfo":[{"key":"X-Api","value":"1"},'
            .. '{"key":"x-civitas-paused-by-platform","value":"true"}]}}}')
        T.ok(rules.strip_marker(one))
        T.eq(one.notification.endpoint.receiverInfo, { { key = "X-Api", value = "1" } })
        local list = T.json('[{"id":"a","notification":{"endpoint":{"receiverInfo":'
            .. '[{"key":"X-Civitas-Paused-By-Platform","value":"true"}]}}},{"id":"b"}]')
        T.ok(rules.strip_marker(list))
        T.eq(list[1].notification.endpoint.receiverInfo, nil)
        T.ok(not rules.strip_marker(T.json('{"id":"x","notification":{"endpoint":{"receiverInfo":'
            .. '[{"key":"X-Api","value":"1"}]}}}')))
        T.ok(not rules.strip_marker({ id = "x" }))
    end)

    T.test("create and patch: the plugin resolves only targets that can pass (E2, AC-30)",
        function()
        local _, f = prep('{"entities":[{"type":"ParkingSpot"}],"notification":{"endpoint":'
            .. '{"uri":"https://hooks.stadt-x.de/n"}}}')
        T.ok(rules.target_needs_lookup(f.parsed_target, { "https://*.stadt-x.de/" }))
        T.ok(not rules.target_needs_lookup(f.parsed_target, { "https://*.example.org/" }))
        local id = rules.build_subscription_id(DS, OWNER, "L1")
        _, f = prep('{"isActive":true}', { mode = "patch", path_id = id })
        T.eq(f.parsed_target, nil, "a PATCH without endpoint has no target")
    end)

    T.test("marker: receiverInfo as a single object is detected in requests (F-4)", function()
        local id = rules.build_subscription_id(DS, OWNER, "L1")
        local b = '{"notification":{"endpoint":{"uri":"https://hooks.stadt-x.de/n",'
            .. '"receiverInfo":{"key":"X-Civitas-Paused-By-Platform","value":"true"}}}}'
        T.denied(400, prep(b, { mode = "patch", path_id = id }))
        T.denied(400, prep('{"entities":[{"type":"ParkingSpot"}],"notification":{"endpoint":'
            .. '{"uri":"https://hooks.stadt-x.de/n","receiverInfo":{"key":'
            .. '"x-civitas-paused-by-platform","value":"false"}}}}'))
        T.ok(prep('{"entities":[{"type":"ParkingSpot"}],"notification":{"endpoint":{"uri":'
            .. '"https://hooks.stadt-x.de/n","receiverInfo":{"key":"X-Api","value":"1"}}}}'))
    end)

    T.test("marker: receiverInfo as a single object is removed from responses (F-4)", function()
        local one = T.json('{"id":"x","notification":{"endpoint":{"uri":"https://a.stadt-x.de/",'
            .. '"receiverInfo":{"key":"X-Civitas-Paused-By-Platform","value":"true"}}}}')
        T.ok(rules.strip_marker(one))
        T.eq(one.notification.endpoint.receiverInfo, nil)
        T.eq(one.notification.endpoint.uri, "https://a.stadt-x.de/")
        local other = T.json('{"id":"x","notification":{"endpoint":{"receiverInfo":'
            .. '{"key":"X-Api","value":"1"}}}}')
        T.ok(not rules.strip_marker(other))
        T.eq(other.notification.endpoint.receiverInfo, { key = "X-Api", value = "1" })
        local id1 = rules.build_subscription_id(DS, OWNER, "1")
        local own = rules.keep_subscriptions(T.json('[{"id":"' .. id1 .. '","notification":'
            .. '{"endpoint":{"receiverInfo":{"key":"X-Civitas-Paused-By-Platform",'
            .. '"value":"true"}}}}]'), { id1 })
        T.eq(own[1].notification.endpoint.receiverInfo, nil)
    end)

    T.test("unpause: PATCH of isActive sends the notification without the marker (E7)",
        function()
        for _, ri in ipairs({
            '[{"key":"X-Api","value":"1"},{"key":"X-Civitas-Paused-By-Platform","value":"true"}]',
            '{"key":"X-Civitas-Paused-By-Platform","value":"true"}',
        }) do
            local stored = T.json('{"id":"s","isActive":false,"notification":{"attributes":'
                .. '["status"],"format":"normalized","status":"ok","timesSent":3,'
                .. '"timesFailed":1,"lastNotification":"2026-10-15T10:00:00Z",'
                .. '"lastSuccess":"2026-10-15T10:00:00Z","lastFailure":"2026-10-14T10:00:00Z",'
                .. '"endpoint":{"uri":"https://hooks.stadt-x.de/n","accept":"application/json",'
                .. '"receiverInfo":' .. ri .. '}}}')
            local n = rules.notification_without_marker(stored)
            T.ok(n, ri)
            T.eq(n.status, nil)
            T.eq(n.timesSent, nil)
            T.eq(n.timesFailed, nil)
            T.eq(n.lastNotification, nil)
            T.eq(n.lastSuccess, nil)
            T.eq(n.lastFailure, nil)
            T.eq(n.attributes, { "status" })
            T.eq(n.format, "normalized")
            T.eq(n.endpoint.uri, "https://hooks.stadt-x.de/n")
            T.ok(not rules.has_pause_entry({ notification = n }), "marker removed")
        end
        local kept = rules.notification_without_marker(T.json('{"notification":{"endpoint":'
            .. '{"uri":"https://hooks.stadt-x.de/n","receiverInfo":[{"key":"X-Api","value":"1"},'
            .. '{"key":"X-Civitas-Paused-By-Platform","value":"true"}]}}}'))
        T.eq(kept.endpoint.receiverInfo, { { key = "X-Api", value = "1" } })
        -- no marker: nothing to change, the PATCH stays as the client sent it
        T.eq(rules.notification_without_marker(T.json('{"notification":{"endpoint":'
            .. '{"uri":"https://hooks.stadt-x.de/n"}}}')), nil)
        T.eq(rules.notification_without_marker({ id = "s" }), nil)
    end)

    T.test("time: ISO 8601 parse and format", function()
        T.eq(rules.parse_datetime("1970-01-01T00:00:00Z"), 0)
        T.eq(rules.parse_datetime("2025-10-15T10:00:00Z"), NOW)
        T.eq(rules.parse_datetime("2025-10-15T12:00:00.500+02:00"), NOW + 0.5)
        T.eq(rules.parse_datetime("2025-10-15"), nil)
        T.eq(rules.format_datetime(NOW), "2025-10-15T10:00:00Z")
    end)
end
