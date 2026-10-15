--
-- SPDX-License-Identifier: EUPL-1.2
-- Copyright (c) 2026 Civitas Connect e. V. and others.
--

-- @context, Link header and JSON-LD key forms (AC-20; regression H1 and M1 of the full variant).
return function(T)
    local rules, idx = T.rules, T.idx
    local pub = "http://api.localhost:9080/v1/contexts/urn:ds:parking:1.0.0"
    local int = "http://portal-backend:8080/v1/contexts/urn:ds:parking:1.0.0"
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
    end)

    T.test("@context member is rewritten to the internal form", function()
        local e = { ["@context"] = pub }
        T.ok(rules.rewrite_context_member(e, idx))
        T.eq(e["@context"], int)
        T.eq(rules.replace_plain('{"@context":"' .. pub .. '"}', T.conf.context_public_base,
            T.conf.context_internal_base), '{"@context":"' .. int .. '"}')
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
