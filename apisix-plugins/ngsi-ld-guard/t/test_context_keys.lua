--
-- SPDX-License-Identifier: EUPL-1.2
-- Copyright (c) 2026 Civitas Connect e. V. and others.
--

-- @context, Link header and JSON-LD key forms (AC-20; regression H1 and M1 of the full variant).
return function(T)
    local rules, idx = T.rules, T.idx
    local pub = "http://api.localhost:9080/v1/datasets/3f6c2a1e-0000-4000-8000-000000000001/parking-api/ngsi-ld/v1/jsonldContexts/urn:ds:parking:1.0.0:ParkingSpot"
    local int = "http://portal-backend:8080/v1/contexts/urn:ds:parking:1.0.0:ParkingSpot"
    local core_ctx = T.conf.core_context
    local foreign = "https://evil.example/context.jsonld"

    T.test("@context: own contexts (public, internal, core, list) are allowed", function()
        T.ok(rules.check_context_value(pub, idx))
        T.ok(rules.check_context_value(int, idx))
        T.ok(rules.check_context_value(core_ctx, idx))
        T.ok(rules.check_context_value(T.json('["' .. pub .. '","' .. core_ctx .. '"]'), idx))
    end)

    T.test("@context: foreign, inline and mixed contexts are blocked (AC-20)", function()
        T.denied(400, rules.check_context_value(foreign, idx))
        T.denied(400, rules.check_context_value(T.json('{"status":"https://evil/x"}'), idx))
        T.denied(400, rules.check_context_value(T.json('["' .. pub .. '","' .. foreign .. '"]'),
            idx))
        T.denied(400, rules.check_context_value(T.json('["' .. pub .. '",{"a":"b"}]'), idx))
        T.denied(400, rules.check_context_value(T.json('[]'), idx))
        T.denied(400, rules.check_context_value(
            "http://api.localhost:9080/v1/contexts/urn:other:1.0.0", idx))
        T.denied(400, rules.check_context_value("http://api.localhost:9080/v1/datasets/3f6c2a1e-0000-4000-8000-000000000001/parking-api/ngsi-ld/v1/jsonldContexts/urn:other:1.0.0", idx))
    end)

    T.test("@context: public form below any named API of the dataset only (D1)", function()
        local base = "http://api.localhost:9080/v1/datasets/"
        local path = "/ngsi-ld/v1/jsonldContexts/urn:ds:parking:1.0.0:ParkingSpot"
        -- allowed: another named API (slug) of the same dataset
        T.eq(rules.context_internal(idx, base .. T.DS .. "/other-api" .. path), int)
        -- blocked: the old public path, another dataset, extra segments, query, fragment
        local bad = {
            "http://api.localhost:9080/v1/contexts/urn:ds:parking:1.0.0:ParkingSpot",
            base .. T.OTHER .. "/parking-api" .. path,
            base .. T.DS .. "/a/b" .. path,
            base .. T.DS .. path,
            base .. T.DS .. "/parking-api" .. path .. "?x=1",
            base .. T.DS .. "/parking-api" .. path .. "#x",
            base .. T.DS .. "/parking-api" .. path .. "/x",
            "http://portal-backend:8080/v1/contexts/urn:other:1.0.0",
            "http://portal-backend:8080/v1/contexts/",
        }
        for _, url in ipairs(bad) do
            T.eq(rules.context_internal(idx, url), nil)
            T.denied(400, rules.check_context_value(url, idx))
        end
        T.eq(rules.public_context_url(idx, "parking-api", "urn:ds:parking:1.0.0:ParkingSpot"), pub)
    end)

    T.test("GET jsonldContexts/{id}: only a context of an entity type of the dataset (V-3)",
        function()
        -- own: one context per entity type, <URN>:<entity type> (V-2)
        T.eq(rules.context_of(idx, "urn:ds:parking:1.0.0:ParkingSpot"), int)
        T.eq(rules.context_of(idx, "urn:ds:site:1.0.0:ParkingSite"),
            "http://portal-backend:8080/v1/contexts/urn:ds:site:1.0.0:ParkingSite")
        -- blocked (404): foreign and unknown IDs, the URN alone, another type of the same URN
        local bad = {
            "urn:other:1.0.0:ParkingSpot",
            "urn:ds:parking:1.0.0",
            "urn:ds:parking:1.0.0:ParkingSite",
            "urn:ds:parking:1.1.0:ParkingSpot",
            "URN:DS:PARKING:1.0.0:ParkingSpot",
            "",
        }
        for _, id in ipairs(bad) do
            T.eq(rules.context_of(idx, id), nil)
        end
        T.eq(rules.context_of(idx, nil), nil)
        -- a context of another dataset is not in the index of this dataset
        local other = rules.build_index({
            dataset_id = T.OTHER,
            context_public_base = "http://api.localhost:9080/v1/datasets/" .. T.OTHER,
            context_internal_base = T.conf.context_internal_base,
            core_context = T.conf.core_context,
            entity_types = { { type = "Weather",
                context_url = "http://portal-backend:8080/v1/contexts/urn:ds:weather:1.0.0:Weather" } },
        })
        T.ok(rules.context_of(other, "urn:ds:weather:1.0.0:Weather"))
        T.eq(rules.context_of(idx, "urn:ds:weather:1.0.0:Weather"), nil)
        T.eq(rules.context_of(other, "urn:ds:parking:1.0.0:ParkingSpot"), nil)
    end)

    T.test("@context member is rewritten to the internal form", function()
        local e = { ["@context"] = pub }
        T.ok(rules.rewrite_context_member(e, idx))
        T.eq(e["@context"], int)
    end)

    T.test("internal_contexts: only @context members change, in objects and batches (R-7)", function()
        local batch = { { ["@context"] = pub, name = pub }, { ["@context"] = { pub, core_ctx } },
                        { id = "x" } }
        T.ok(rules.internal_contexts(batch, idx))
        T.eq(batch[1]["@context"], int)
        T.eq(batch[1].name, pub)
        T.eq(batch[2]["@context"][1], int)
        T.eq(batch[2]["@context"][2], core_ctx)
        -- a notification target with the public form of a context URL stays as it is
        local sub = { ["@context"] = pub, notification = { endpoint = { uri = pub } } }
        T.ok(rules.internal_contexts(sub, idx))
        T.eq(sub.notification.endpoint.uri, pub)
        T.eq(rules.internal_contexts({ id = "x" }, idx), false)
        T.eq(rules.internal_contexts("x", idx), false)
    end)

    T.test("Link header: own context is allowed and rewritten to internal", function()
        local v = rules.check_link_header('<' .. pub .. '>; rel="' .. rules.CONTEXT_REL
            .. '"; type="application/ld+json"', idx)
        T.eq(v, rules.link_value(int))
    end)

    T.test("Link header: a non-context link is dropped", function()
        T.eq(rules.check_link_header('<https://x.example/>; rel="next"', idx), false)
    end)

    T.test("Link header: foreign context is blocked", function()
        T.denied(400, rules.check_link_header('<' .. foreign .. '>; rel="'
            .. rules.CONTEXT_REL .. '"', idx))
    end)

    T.test("Link header: second context link is blocked (regression M1)", function()
        T.denied(400, rules.check_link_header('<' .. pub .. '>; rel="' .. rules.CONTEXT_REL
            .. '", <' .. foreign .. '>; rel="' .. rules.CONTEXT_REL .. '"', idx))
        T.denied(400, rules.check_link_header({ '<' .. pub .. '>; rel="' .. rules.CONTEXT_REL
            .. '"', '<' .. foreign .. '>; rel="' .. rules.CONTEXT_REL .. '"' }, idx))
        -- even two links to the own context
        T.denied(400, rules.check_link_header('<' .. pub .. '>; rel="' .. rules.CONTEXT_REL
            .. '", <' .. pub .. '>; rel="' .. rules.CONTEXT_REL .. '"', idx))
    end)

    T.test("Link header: malformed value is blocked", function()
        T.denied(400, rules.check_link_header(pub .. '; rel="' .. rules.CONTEXT_REL .. '"', idx))
    end)

    T.test("keys: compact keys are allowed, also @none in a languageMap", function()
        T.ok(rules.check_keys(T.json('{"id":"x","type":"T","@context":"' .. pub
            .. '","status":{"type":"Property","value":{"a":1},"observedAt":"x"},'
            .. '"name":{"type":"LanguageProperty","languageMap":{"de":"a","@none":"b"}}}')))
    end)

    T.test("keys: prefixed and full IRI keys are blocked (regression H1)", function()
        local bad = {
            '{"ngsi-ld:status":{"value":1}}',
            '{"https://uri.etsi.org/ngsi-ld/location":{"value":1}}',
            '{"status":{"type":"Property","value":1,"ngsi-ld:observedAt":"x"}}',
            '{"notification":{"endpoint":{"uri":"https://a.stadt-x.de/","ngsi-ld:uri":"x"}}}',
            '{"@id":"urn:ngsi-ld:x"}',
            '{"@type":"T"}',
            '{"status":{"@value":1}}',
            '{"status":{"value":{"@context":"x"}}}',
            '{"a/b":1}',
            '{"":1}',
            '{"name":{"languageMap":{"@language":"de"}}}',
            '{"list":[{"ngsi-ld:x":1}]}',
        }
        for _, b in ipairs(bad) do
            T.denied_m(400, b, rules.check_keys(T.json(b)))
        end
    end)
end
