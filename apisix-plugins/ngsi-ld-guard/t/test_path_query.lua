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

    T.test("path: the Dataset in the path is a fact for OPA (D10)", function()
        T.eq(rules.parse_path(base .. "/entities").dataset, DS)
        -- OPA compares it with the Dataset of the route (Rego test_path_dataset_*)
        T.eq(rules.parse_path("/v1/datasets/" .. OTHER .. "/x/ngsi-ld/v1/entities").dataset, OTHER)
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

    T.test("ids: prefix of the dataset (allowed and blocked)", function()
        T.ok(rules.has_dataset_prefix(T.id("ParkingSpot:1"), DS))
        T.ok(not rules.has_dataset_prefix(T.id("ParkingSpot:1", OTHER), DS))
        T.ok(not rules.has_dataset_prefix("urn:ngsi-ld:ParkingSpot:43", DS))
        T.ok(not rules.has_dataset_prefix("urn:ngsi-ld:" .. DS .. ":", DS))
        T.ok(not rules.has_dataset_prefix("urn:ngsi-ld:" .. DS .. "0:x", DS))
        T.ok(not rules.has_dataset_prefix(nil, DS))
    end)

    T.test("query id list: every ID goes to OPA (D10)", function()
        T.eq(rules.split_ids(T.id("A:1") .. "," .. T.id("A:2", OTHER)),
            { T.id("A:1"), T.id("A:2", OTHER) })
        T.eq(rules.split_ids(T.id("A:1") .. ","), { T.id("A:1"), "" })
        T.denied(400, rules.split_ids(""))
        T.denied(400, rules.split_ids(true))
    end)

    -- The literal start goes to OPA; OPA decides that it holds the prefix (AC-11, Rego
    -- test_id_pattern_*). After the decision the plugin wraps the rest.
    local function wrap(pat)
        local parsed, st, r = rules.parse_id_pattern(pat)
        if not parsed then
            return nil, st, r
        end
        return rules.wrap_id_pattern(parsed, DS)
    end

    T.test("idPattern: allowed patterns are wrapped", function()
        local p = "^urn:ngsi-ld:" .. DS .. ":"
        T.eq(wrap(p .. "ParkingSpot:.*"), p .. "(?:ParkingSpot:.*)")
        T.eq(wrap("^urn\\:ngsi\\-ld\\:" .. DS:gsub("%-", "\\-") .. "\\:x.*"), p .. "(?:x.*)")
        T.eq(wrap(p), p .. "(?:)")
        T.ok(wrap(p .. "[a|b]+"))
        T.ok(wrap(p .. "(?:Parking(Spot)?)?"))
        T.ok(wrap(p .. "(?:ParkingSpot):[0-9]{1,3}\\.\\d"))
        T.ok(wrap(p .. "a\\|b"))
        T.ok(wrap(p .. "[^\\]]"))
        T.eq(wrap(p .. "x*"), p .. "(?:x*)")
    end)

    T.test("idPattern: the literal start is a fact for OPA", function()
        local p = "urn:ngsi-ld:" .. DS .. ":"
        T.eq(rules.parse_id_pattern("^" .. p .. "Parking.*").literal, p .. "Parking")
        T.eq(rules.parse_id_pattern("^urn\\:ngsi\\-ld\\:" .. DS .. "\\:x").literal, p .. "x")
        -- no anchor: no literal start
        T.eq(rules.parse_id_pattern(p .. ".*").literal, "")
        -- a character before a quantifier is optional: it is no part of the literal start
        T.eq(rules.parse_id_pattern("^" .. p .. "?.*").literal, "urn:ngsi-ld:" .. DS)
        T.eq(rules.parse_id_pattern("^" .. p .. "x{0,1}").literal, p)
        T.eq(rules.parse_id_pattern("^urn:ngsi-ld:.*").literal, "urn:ngsi-ld:")
        T.eq(rules.parse_id_pattern("^urn:ngsi-ld:" .. OTHER .. ":.*").literal,
            "urn:ngsi-ld:" .. OTHER .. ":")
        T.denied(400, rules.parse_id_pattern("^\\x75rn:ngsi-ld:" .. DS .. ":"))
        -- without the prefix in the literal start, the plugin never wraps (fail closed)
        T.eq(wrap("^urn:ngsi-ld:.*"), nil)
        T.eq(wrap("^" .. p:sub(1, -2) .. "?x"), nil)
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
        local outside = {
            ["^urn:ngsi-ld:" .. OTHER .. ":.*"] = true, ["urn:ngsi-ld:" .. DS .. ":.*"] = true,
            [".*"] = true, ["^urn:ngsi-ld:.*"] = true,
        }
        for _, pat in ipairs(blocked) do
            if outside[pat] then
                -- the form is valid; the literal start lacks the prefix, so OPA denies it
                local parsed = rules.parse_id_pattern(pat)
                T.ok(parsed and not rules.starts_with(parsed.literal, "urn:ngsi-ld:" .. DS .. ":"),
                    pat)
                T.eq(wrap(pat), nil, pat)
            else
                T.denied_m(400, pat, rules.parse_id_pattern(pat))
            end
        end
        T.denied(400, rules.parse_id_pattern(nil))
    end)

    T.test("query scope: facts, then default idPattern, wrapped idPattern, id list", function()
        local function scoped(args)
            local scope, st, r = rules.query_scope(args)
            if not scope then
                return nil, st, r
            end
            return rules.scope_query_args(args, DS, scope), scope
        end
        local a = scoped({ type = "ParkingSpot" })
        T.eq(a.idPattern, "^urn:ngsi-ld:" .. DS .. ":.*")
        local s
        a, s = scoped({ idPattern = "^urn:ngsi-ld:" .. DS .. ":P.*" })
        T.eq(a.idPattern, "^urn:ngsi-ld:" .. DS .. ":(?:P.*)")
        T.eq(s.id_patterns, { "urn:ngsi-ld:" .. DS .. ":P" })
        a, s = scoped({ id = T.id("P:1") .. "," .. T.id("P:2", OTHER) })
        T.eq(a.idPattern, nil)
        T.eq(s.ids, { T.id("P:1"), T.id("P:2", OTHER) })
        T.denied(400, scoped({ idPattern = "^urn:ngsi-ld:" .. DS .. ":x|.*" }))
        -- a pattern outside the Dataset is never wrapped (OPA denies it first)
        T.denied(400, rules.scope_query_args({ idPattern = "^urn:ngsi-ld:.*" }, DS,
            rules.query_scope({ idPattern = "^urn:ngsi-ld:.*" })))
    end)

    T.test("common args: joinLevel is a fact (AC-42), join values, repeated parameters", function()
        local args, level = rules.check_common_args({ join = "inline", joinLevel = "1" })
        T.ok(args)
        T.eq(level, 1)
        -- OPA compares the level with max_join_level (Rego test_join_level_*)
        args, level = rules.check_common_args({ join = "inline", joinLevel = "2" })
        T.eq(level, 2)
        T.eq(select(2, rules.check_common_args({ join = "flat" })), nil)
        T.denied(400, rules.check_common_args({ joinLevel = "-1" }))
        T.denied(400, rules.check_common_args({ joinLevel = "1.5" }))
        T.denied(400, rules.check_common_args({ join = "deep" }))
    end)

    T.test("H-1: pick and omit together with join are rejected (query and query body)",
        function()
        T.denied_m(400, "omit=refDevice{id}", rules.check_common_args(
            { join = "inline", joinLevel = "1", omit = "refDevice{id}" }))
        T.denied_m(400, "pick", rules.check_common_args(
            { join = "inline", pick = "id,refDevice{status,temperature}" }))
        T.denied_m(400, "flat", rules.check_common_args({ join = "flat", pick = "id" }))
        T.denied_m(400, "joinLevel only", rules.check_common_args(
            { joinLevel = "1", omit = "status" }))
        T.denied_m(400, "repeated pick", rules.check_common_args(
            { join = "inline", pick = { "id", "status" } }))
        T.ok(rules.check_common_args({ pick = "id,status" }), "pick without join")
        T.ok(rules.check_common_args({ omit = "status" }), "omit without join")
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
        T.denied(400, rules.check_common_args({ idPattern = { "a", "b" } }))
        T.denied(400, rules.check_common_args({ id = true }))
        T.denied(400, rules.check_common_args({ entityMap = "true" }))
    end)

    T.test("keyValues detection", function()
        T.ok(rules.is_key_values({ options = "keyValues" }))
        T.ok(rules.is_key_values({ options = "sysAttrs,simplified" }))
        T.ok(rules.is_key_values({ format = "simplified" }))
        T.ok(not rules.is_key_values({ options = "normalized" }))
        T.ok(rules.has_option({ options = "update,keyValues" }, "update"))
    end)
end
