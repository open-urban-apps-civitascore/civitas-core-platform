--
-- SPDX-License-Identifier: EUPL-1.2
-- Copyright (c) 2026 Civitas Connect e. V. and others.
--

-- Path, endpoint and query rules (AC-7, AC-10, AC-11, AC-12, AC-42; threat check: encoded
-- paths, path parameters, idPattern).
return function(T)
    local rules, DS, OTHER = T.rules, T.DS, T.OTHER
    local base = "/v1/datasets/" .. DS .. "/parking/ngsi-ld/v1"

    T.test("path: allowed NGSI-LD path gives the segments", function()
        local p = rules.parse_path(base .. "/entities/" .. T.id("ParkingSpot:1"), DS)
        T.eq(p.slug, "parking")
        T.eq(p.segs, { "entities", T.id("ParkingSpot:1") })
    end)

    T.test("path: blocked ';' path parameter (regression C1 full variant)", function()
        T.denied(400, rules.parse_path(base .. "/entities;a=b", DS))
        T.denied(400, rules.parse_path("/v1/datasets/" .. DS .. ";x/parking/ngsi-ld/v1/entities",
            DS))
        T.denied(400, rules.parse_path(base .. "/entities/..;/x", DS))
    end)

    T.test("path: blocked %-encoded segment left after decoding (double encoding)", function()
        -- the client sent %2565ntities; nginx decoded it once to %65ntities
        T.denied(400, rules.parse_path(base .. "/%65ntities", DS))
        T.denied(400, rules.parse_path(base .. "/entities/urn%3Angsi-ld%3A" .. DS, DS))
        T.denied(400, rules.parse_path(base .. "/entities\\x", DS))
        T.denied(400, rules.parse_path(base .. "/entities/a b", DS))
    end)

    T.test("path: dataset in the path must be the dataset of the route", function()
        T.ok(rules.parse_path(base .. "/entities", DS))
        T.denied(404, rules.parse_path("/v1/datasets/" .. OTHER .. "/x/ngsi-ld/v1/entities", DS))
    end)

    T.test("path: empty and relative segments, other prefixes are 404", function()
        T.denied(404, rules.parse_path(base .. "//entities", DS))
        T.denied(404, rules.parse_path(base .. "/entities/", DS))
        T.denied(404, rules.parse_path(base .. "/entities/../types", DS))
        T.denied(404, rules.parse_path(base, DS))
        T.denied(404, rules.parse_path(base .. "x/entities", DS))
        T.denied(404, rules.parse_path("/v1/datasets/" .. DS .. "/parking/ngsi-ld/v2/entities", DS))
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

    T.test("ids: prefix of the dataset (allowed and blocked)", function()
        T.ok(rules.has_dataset_prefix(T.id("ParkingSpot:1"), DS))
        T.ok(not rules.has_dataset_prefix(T.id("ParkingSpot:1", OTHER), DS))
        T.ok(not rules.has_dataset_prefix("urn:ngsi-ld:ParkingSpot:43", DS))
        T.ok(not rules.has_dataset_prefix("urn:ngsi-ld:" .. DS .. ":", DS))
        T.ok(not rules.has_dataset_prefix("urn:ngsi-ld:" .. DS .. "0:x", DS))
        T.ok(not rules.has_dataset_prefix(nil, DS))
    end)

    T.test("query id list: every id needs the prefix", function()
        T.ok(rules.check_ids(T.id("A:1") .. "," .. T.id("A:2"), DS))
        T.denied(400, rules.check_ids(T.id("A:1") .. "," .. T.id("A:2", OTHER), DS))
        T.denied(400, rules.check_ids("", DS))
        T.denied(400, rules.check_ids(T.id("A:1") .. ",", DS))
    end)

    T.test("idPattern: allowed patterns are wrapped", function()
        local p = "^urn:ngsi-ld:" .. DS .. ":"
        T.eq(rules.check_id_pattern(p .. "ParkingSpot:.*", DS),
            p .. "(?:ParkingSpot:.*)")
        T.eq(rules.check_id_pattern("^urn\\:ngsi\\-ld\\:" .. DS:gsub("%-", "\\-") .. "\\:x.*", DS),
            p .. "(?:x.*)")
        T.eq(rules.check_id_pattern(p, DS), p .. "(?:)")
        T.ok(rules.check_id_pattern(p .. "[a|b]+", DS))
        T.ok(rules.check_id_pattern(p .. "(?:Parking(Spot)?)?", DS))
        T.ok(rules.check_id_pattern(p .. "(?:ParkingSpot):[0-9]{1,3}\\.\\d", DS))
        T.ok(rules.check_id_pattern(p .. "a\\|b", DS))
        T.ok(rules.check_id_pattern(p .. "[^\\]]", DS))
    end)

    T.test("idPattern: blocked alternation, groups, lookarounds (AC-11)", function()
        local p = "^urn:ngsi-ld:" .. DS .. ":"
        local blocked = {
            p .. "x|.*",                       -- AC-11
            p .. "(x|.*)",
            p .. "x)|(.*",                     -- closes the wrapper group
            p .. "x)",
            p .. "(x",
            p .. "(?=x)",
            p .. "(?!x)",
            p .. "(?i)x",
            p .. "(?<n>x)",
            p .. "(?<=x)",
            p .. "\\Q(\\E).*|(.*]?",            -- Java quoting hides a parenthesis
            p .. "\\Q[\\E).*|(.*]?",
            p .. "\\x7c.*",                     -- escaped '|'
            p .. "\\1",
            p .. "[[]|.*",                      -- nested bracket
            p .. "[]|.*]",                      -- ']' first in a bracket
            p .. "[a&&b]",
            p .. "[abc",
            p .. "abc]|x",
            p .. "x\n",
            "^urn:ngsi-ld:" .. OTHER .. ":.*",
            "urn:ngsi-ld:" .. DS .. ":.*",
            ".*",
            "^urn:ngsi-ld:.*",
            p .. string.rep("a", 300),
        }
        for _, pat in ipairs(blocked) do
            T.denied_m(400, pat, rules.check_id_pattern(pat, DS))
        end
        T.denied(400, rules.check_id_pattern(nil, DS))
    end)

    T.test("query scope: default idPattern, wrapped idPattern, id list", function()
        local a = rules.scope_query_args({ type = "ParkingSpot" }, DS)
        T.eq(a.idPattern, "^urn:ngsi-ld:" .. DS .. ":.*")
        a = rules.scope_query_args({ idPattern = "^urn:ngsi-ld:" .. DS .. ":P.*" }, DS)
        T.eq(a.idPattern, "^urn:ngsi-ld:" .. DS .. ":(?:P.*)")
        a = rules.scope_query_args({ id = T.id("P:1") }, DS)
        T.eq(a.idPattern, nil)
        T.denied(400, rules.scope_query_args({ id = T.id("P:1", OTHER) }, DS))
        T.denied(400, rules.scope_query_args({ idPattern = "^urn:ngsi-ld:" .. DS .. ":x|.*" }, DS))
    end)

    T.test("common args: joinLevel limit (AC-42), join values, repeated parameters", function()
        T.ok(rules.check_common_args({ join = "inline", joinLevel = "1" }, 1))
        T.ok(rules.check_common_args({ join = "flat" }, 1))
        T.denied(400, rules.check_common_args({ join = "inline", joinLevel = "2" }, 1))
        T.denied(400, rules.check_common_args({ joinLevel = "-1" }, 1))
        T.denied(400, rules.check_common_args({ join = "deep" }, 1))
    end)

    T.test("H-1: pick and omit together with join are rejected (query and query body)",
        function()
        T.denied_m(400, "omit=refDevice{id}", rules.check_common_args(
            { join = "inline", joinLevel = "1", omit = "refDevice{id}" }, 1))
        T.denied_m(400, "pick", rules.check_common_args(
            { join = "inline", pick = "id,refDevice{status,temperature}" }, 1))
        T.denied_m(400, "flat", rules.check_common_args({ join = "flat", pick = "id" }, 1))
        T.denied_m(400, "joinLevel only", rules.check_common_args(
            { joinLevel = "1", omit = "status" }, 1))
        T.denied_m(400, "repeated pick", rules.check_common_args(
            { join = "inline", pick = { "id", "status" } }, 1))
        T.ok(rules.check_common_args({ pick = "id,status" }, 1), "pick without join")
        T.ok(rules.check_common_args({ omit = "status" }, 1), "omit without join")
        T.denied_m(400, "POST query body pick", rules.check_pick_join({ join = "inline" },
            { type = "Query", pick = "id,refDevice{status}" }))
        T.denied_m(400, "POST query body omit", rules.check_pick_join({ joinLevel = "1" },
            { type = "Query", omit = "refDevice{id}" }))
        T.ok(rules.check_pick_join({}, { type = "Query", pick = "id" }), "body pick, no join")
        T.ok(rules.check_pick_join({ join = "inline" }, { type = "Query" }), "join, no pick")
        local joined, inline = rules.join_mode({ join = "flat" })
        T.ok(joined and not inline)
        joined, inline = rules.join_mode({ joinLevel = "1" })
        T.ok(joined and inline, "joinLevel alone counts as inline (fail closed)")
        joined, inline = rules.join_mode({})
        T.ok(not joined and not inline)
        T.denied(400, rules.check_common_args({ idPattern = { "a", "b" } }, 1))
        T.denied(400, rules.check_common_args({ id = true }, 1))
        T.denied(400, rules.check_common_args({ entityMap = "true" }, 1))
    end)

    T.test("keyValues detection", function()
        T.ok(rules.is_key_values({ options = "keyValues" }))
        T.ok(rules.is_key_values({ options = "sysAttrs,simplified" }))
        T.ok(rules.is_key_values({ format = "simplified" }))
        T.ok(not rules.is_key_values({ options = "normalized" }))
        T.ok(rules.has_option({ options = "update,keyValues" }, "update"))
    end)
end
