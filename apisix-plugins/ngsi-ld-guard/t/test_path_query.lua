--
-- SPDX-License-Identifier: EUPL-1.2
-- Copyright (c) 2026 Civitas Connect e. V. and others.
--

-- Path, endpoint and query rules (AC-7, AC-12; threat check: encoded paths, path parameters).
return function(T)
    local rules, DS = T.rules, T.DS
    local base = "/v1/datasets/" .. DS .. "/parking/ngsi-ld/v1"

    T.test("path: allowed NGSI-LD path gives the segments", function()
        local p = rules.parse_path(base .. "/entities/" .. T.id("ParkingSpot:1"))
        T.eq(p.slug, "parking")
        T.eq(p.segs, { "entities", T.id("ParkingSpot:1") })
    end)

    T.test("path: blocked ';' path parameter (regression C1 full variant)", function()
        T.denied(400, rules.parse_path(base .. "/entities;a=b"))
        T.denied(400, rules.parse_path("/v1/datasets/" .. DS .. ";x/parking/ngsi-ld/v1/entities"))
        T.denied(400, rules.parse_path(base .. "/entities/..;/x"))
    end)

    T.test("path: blocked %-encoded segment left after decoding (double encoding)", function()
        -- the client sent %2565ntities; nginx decoded it once to %65ntities
        T.denied(400, rules.parse_path(base .. "/%65ntities"))
        T.denied(400, rules.parse_path(base .. "/entities/urn%3Angsi-ld%3A" .. DS))
        T.denied(400, rules.parse_path(base .. "/entities\\x"))
        T.denied(400, rules.parse_path(base .. "/entities/a b"))
    end)

    T.test("path: slug must have the form of a named API slug (T-7)", function()
        T.ok(rules.parse_path(base .. "/entities"))
        for _, slug in ipairs({ "Parking", "-a", "a-", string.rep("a", 33), "a_b" }) do
            T.denied_m(404, slug, rules.parse_path("/v1/datasets/" .. DS .. "/" .. slug
                .. "/ngsi-ld/v1/entities"))
        end
    end)

    T.test("path: empty and relative segments, other prefixes are 404", function()
        T.denied(404, rules.parse_path(base .. "//entities"))
        T.denied(404, rules.parse_path(base .. "/entities/"))
        T.denied(404, rules.parse_path(base .. "/entities/../types"))
        T.denied(404, rules.parse_path(base))
        T.denied(404, rules.parse_path(base .. "x/entities"))
        T.denied(404, rules.parse_path("/v1/datasets/" .. DS .. "/parking/ngsi-ld/v2/entities"))
    end)

    T.test("endpoints: blocked endpoints are 403 (AC-12)", function()
        for _, e in ipairs({ "csourceRegistrations", "csourceSubscriptions", "entityMap",
                             "jsonldContexts", "notifications" }) do
            T.denied_m(403, e, rules.classify("GET", { e }))
            T.denied_m(403, e, rules.classify("POST", { e, "x" }))
        end
    end)

    T.test("endpoints: only GET jsonldContexts/{id} is open (D1, AC-12)", function()
        local r = rules.classify("GET", { "jsonldContexts", "urn:ds:parking:1.0.0:ParkingSpot" })
        T.eq(r.kind, "serve_context")
        T.eq(r.id, "urn:ds:parking:1.0.0:ParkingSpot")
        for _, m in ipairs({ "POST", "PUT", "PATCH", "DELETE" }) do
            T.denied_m(403, m, rules.classify(m, { "jsonldContexts", "urn:ds:parking:1.0.0:ParkingSpot" }))
        end
        T.denied(403, rules.classify("GET", { "jsonldContexts" }))
        T.denied(403, rules.classify("GET", { "jsonldContexts", "a", "b" }))
    end)

    T.test("endpoints: allowed endpoints are classified", function()
        T.eq(rules.classify("GET", { "entities" }).kind, "query_entities")
        T.eq(rules.classify("POST", { "entities" }).kind, "create_entity")
        T.eq(rules.classify("PATCH", { "entities", "x" }).kind, "merge_entity")
        T.eq(rules.classify("DELETE", { "entities", "x", "attrs", "a" }).kind, "delete_attr")
        T.eq(rules.classify("POST", { "entityOperations", "upsert" }).op, "upsert")
        T.eq(rules.classify("POST", { "entityOperations", "query" }).kind, "query_post")
        T.eq(rules.classify("GET", { "types", "T" }).name, "T")
        T.eq(rules.classify("GET", { "temporal", "entities", "x" }).kind, "temporal_entity")
        T.eq(rules.classify("DELETE", { "subscriptions", "s" }).kind, "subscription")
        -- E8: the temporal query by POST is a read; the handler checks the history switch
        -- first (503) and then the method (405)
        T.eq(rules.classify("POST", { "temporal", "entityOperations", "query" }).kind,
            "temporal_query_post")
    end)

    T.test("endpoints: unknown path 404, other method 405", function()
        T.denied(404, rules.classify("GET", { "info", "sourceIdentity" }))
        T.denied(404, rules.classify("GET", { "entities", "a", "b", "c", "d" }))
        T.denied(404, rules.classify("POST", { "entityOperations", "purge" }))
        T.denied(404, rules.classify("POST", { "temporal", "entityOperations", "create" }))
        T.denied(404, rules.classify("POST", { "temporal", "entityOperations", "query", "x" }))
        T.denied(405, rules.classify("DELETE", { "entities" }))
        T.denied(405, rules.classify("POST", { "types" }))
        T.denied(405, rules.classify("PUT", { "subscriptions", "s" }))
    end)

    T.test("common args: entity maps are rejected, other parameters go to the broker", function()
        T.denied(400, rules.check_common_args({ entityMap = "true" }))
        T.ok(rules.check_common_args({ idPattern = "^urn:ngsi-ld:ParkingSpot:.*", join = "inline",
                                       joinLevel = "3", pick = "id,status" }))
        T.ok(rules.check_common_args({}))
    end)

    T.test("keyValues detection", function()
        T.ok(rules.is_key_values({ options = "keyValues" }))
        T.ok(rules.is_key_values({ options = "sysAttrs,simplified" }))
        T.ok(rules.is_key_values({ format = "simplified" }))
        T.ok(not rules.is_key_values({ options = "normalized" }))
        T.ok(rules.has_option({ options = "update,keyValues" }, "update"))
    end)
end