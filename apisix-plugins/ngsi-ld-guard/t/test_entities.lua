--
-- SPDX-License-Identifier: EUPL-1.2
-- Copyright (c) 2026 Civitas Connect e. V. and others.
--

-- Writes: payload forms, value validation, IDs, batches (AC-14, AC-17 to AC-20).
return function(T)
    local rules, idx, DS, OTHER = T.rules, T.idx, T.DS, T.OTHER
    local pub = "http://api.localhost:9080/v1/datasets/3f6c2a1e-0000-4000-8000-000000000001/parking-api/ngsi-ld/v1/jsonldContexts/urn:ds:parking:1.0.0:ParkingSpot"

    local function create(body, opts)
        opts = opts or {}
        return rules.validate_entity(T.json(body), idx, {
            mode = opts.mode or "create", path_id = opts.path_id,
            key_values = opts.key_values, validator = T.validator,
        })
    end

    local id1 = T.id("ParkingSpot:1")

    T.test("entity: normalized form is allowed", function()
        T.ok(create('{"id":"' .. id1 .. '","type":"ParkingSpot","@context":"' .. pub .. '",'
            .. '"status":{"type":"Property","value":"free","observedAt":"2026-10-15T10:00:00Z"},'
            .. '"capacity":{"type":"Property","value":3,"unitCode":"C62"},'
            .. '"refParkingSite":{"type":"Relationship","object":"' .. T.id("ParkingSite:1") .. '"},'
            .. '"location":{"type":"GeoProperty","value":{"type":"Point","coordinates":[7,51]}},'
            .. '"name":{"type":"LanguageProperty","languageMap":{"de":"Platz"}}}'))
    end)

    T.test("entity: concise form is allowed", function()
        T.ok(create('{"id":"' .. id1 .. '","type":"ParkingSpot","status":"free",'
            .. '"capacity":{"value":3},"refParkingSite":{"object":"urn:ngsi-ld:x"},'
            .. '"location":{"type":"Point","coordinates":[7,51]},'
            .. '"name":{"languageMap":{"de":"Platz"}}}'))
    end)

    T.test("entity: keyValues form is allowed", function()
        T.ok(create('{"id":"' .. id1 .. '","type":"ParkingSpot","status":"free","capacity":3,'
            .. '"refParkingSite":"urn:ngsi-ld:x","location":{"type":"Point","coordinates":[7,51]}}',
            { key_values = true }))
    end)

    T.test("entity: multi-attribute instances are validated one by one", function()
        T.ok(create('{"id":"' .. id1 .. '","type":"ParkingSpot","status":"free","capacity":['
            .. '{"type":"Property","value":1,"datasetId":"urn:a"},{"value":2,"datasetId":"urn:b"}]}'))
        T.denied(400, create('{"id":"' .. id1 .. '","type":"ParkingSpot","status":"free",'
            .. '"capacity":[{"type":"Property","value":1},{"value":-2,"datasetId":"urn:b"}]}'))
    end)

    T.test("entity: ID without the dataset is blocked and names the prefix (AC-17)", function()
        local ok, st, reason = create('{"id":"urn:ngsi-ld:ParkingSpot:43","type":"ParkingSpot",'
            .. '"status":"free"}')
        T.denied(400, ok, st, reason)
        T.ok(reason:find("urn:ngsi-ld:" .. DS .. ":", 1, true), reason)
    end)

    T.test("entity: ID of another dataset is blocked (AC-18)", function()
        T.denied(400, create('{"id":"' .. T.id("ParkingSpot:1", OTHER)
            .. '","type":"ParkingSpot","status":"free"}'))
        T.denied(400, create('{"type":"ParkingSpot","status":"free"}'))
    end)

    T.test("entity: body ID must equal the path ID", function()
        T.ok(create('{"id":"' .. id1 .. '","status":"free"}', { mode = "partial", path_id = id1 }))
        T.denied(400, create('{"id":"' .. T.id("ParkingSpot:2") .. '","status":"free"}',
            { mode = "partial", path_id = id1 }))
    end)

    T.test("entity: type must be a type of the dataset", function()
        T.ok(create('{"id":"' .. id1 .. '","type":["ParkingSpot","ParkingSite"],"status":"free"}'))
        T.denied(400, create('{"id":"' .. id1 .. '","type":"WeatherObserved","status":"free"}'))
        T.denied(400, create('{"id":"' .. id1
            .. '","type":"https://smartdatamodels.org/ParkingSpot","status":"free"}'))
        T.denied(400, create('{"id":"' .. id1 .. '","status":"free"}'))
        T.denied(400, create('{"id":"' .. id1 .. '","type":["ParkingSpot","Foo"],"status":"free"}'))
    end)

    T.test("entity: type part of the ID must match the entity type (G-3)", function()
        -- allowed: the ID type is the type, or one of several types
        T.ok(create('{"id":"' .. id1 .. '","type":"ParkingSpot","status":"free"}'))
        T.ok(create('{"id":"' .. T.id("ParkingSite:1")
            .. '","type":["ParkingSpot","ParkingSite"],"status":"free"}'))
        T.ok(create('{"status":"free"}', { mode = "partial", path_id = id1 }))
        -- blocked: ID type differs from the body type
        local ok, st, reason = create('{"id":"' .. id1 .. '","type":"ParkingSite"}')
        T.denied(400, ok, st, reason)
        T.ok(reason:find("ParkingSpot", 1, true), reason)
        -- blocked: ID type is no type of the dataset, also with only a path ID
        T.denied(400, create('{"id":"' .. T.id("Evil:1") .. '","type":"ParkingSpot","status":"free"}'))
        T.denied(400, create('{"status":"free"}', { mode = "partial", path_id = T.id("Evil:1") }))
        -- blocked: no type part at all
        T.denied(400, create('{"id":"' .. T.id("1") .. '","type":"ParkingSpot","status":"free"}'))
    end)

    T.test("entity: unknown attribute is blocked (AC-19 cause)", function()
        local ok, st, reason = create('{"id":"' .. id1
            .. '","type":"ParkingSpot","status":"free","colour":"red"}')
        T.denied(400, ok, st, reason)
        T.ok(reason:find("colour", 1, true))
        -- an attribute of the other type of the dataset
        T.denied(400, create('{"id":"' .. id1
            .. '","type":"ParkingSpot","status":"free","address":"x"}'))
        -- system attributes
        T.denied(400, create('{"id":"' .. id1
            .. '","type":"ParkingSpot","status":"free","createdAt":"x"}'))
    end)

    T.test("entity: location only when declared", function()
        T.ok(create('{"id":"' .. T.id("ParkingSpot:1")
            .. '","type":"ParkingSpot","status":"free","location":{"type":"Point","coordinates":[1,2]}}'))
        T.denied(400, create('{"id":"' .. T.id("ParkingSite:1")
            .. '","type":"ParkingSite","location":{"type":"Point","coordinates":[1,2]}}'))
    end)

    T.test("entity: NGSI-LD type must match the declaration (incl. L2 types)", function()
        T.denied(400, create('{"id":"' .. id1 .. '","type":"ParkingSpot","status":"free",'
            .. '"refParkingSite":{"type":"Property","value":"x"}}'))
        T.denied(400, create('{"id":"' .. id1 .. '","type":"ParkingSpot","status":"free",'
            .. '"refParkingSite":{"value":"x"}}'))
        T.denied(400, create('{"id":"' .. id1 .. '","type":"ParkingSpot",'
            .. '"status":{"type":"JsonProperty","json":{"a":1}}}'))
        T.denied(400, create('{"id":"' .. id1 .. '","type":"ParkingSpot",'
            .. '"status":{"type":"VocabProperty","vocab":"free"}}'))
        T.denied(400, create('{"id":"' .. id1 .. '","type":"ParkingSpot","status":"free",'
            .. '"capacity":{"object":"urn:x"}}'))
    end)

    T.test("entity: values are validated against the value schema", function()
        T.denied(400, create('{"id":"' .. id1 .. '","type":"ParkingSpot","status":"broken"}'))
        T.denied(400, create('{"id":"' .. id1
            .. '","type":"ParkingSpot","status":"free","capacity":{"value":"abc"}}'))
        T.denied(400, create('{"id":"' .. id1
            .. '","type":"ParkingSpot","status":"free","capacity":-1}', { key_values = true }))
        T.denied(400, create('{"id":"' .. id1 .. '","type":"ParkingSpot","status":"free",'
            .. '"location":{"type":"GeoProperty","value":{"coordinates":[1,2]}}}'))
        T.denied(400, create('{"id":"' .. id1
            .. '","type":"ParkingSpot","status":{"type":"Property","value":null}}'))
        T.denied(400, create('{"id":"' .. id1 .. '","type":"ParkingSpot","status":null}'))
    end)

    T.test("entity: required attributes on create and replace, not on partial", function()
        T.denied(400, create('{"id":"' .. id1 .. '","type":"ParkingSpot","capacity":1}'))
        T.denied(400, create('{"type":"ParkingSpot","capacity":1}',
            { mode = "replace", path_id = id1 }))
        T.ok(create('{"capacity":1}', { mode = "partial", path_id = id1 }))
    end)

    T.test("entity: foreign @context and prefixed keys are blocked", function()
        T.denied(400, create('{"id":"' .. id1 .. '","type":"ParkingSpot","status":"free",'
            .. '"@context":"https://evil.example/c.jsonld"}'))
        T.denied(400, create('{"id":"' .. id1 .. '","type":"ParkingSpot","status":"free",'
            .. '"ngsi-ld:capacity":{"value":1}}'))
        T.denied(400, create('{"id":"' .. id1 .. '","@id":"' .. T.id("X:1", OTHER)
            .. '","type":"ParkingSpot","status":"free"}'))
    end)

    T.test("attribute fragment: PATCH and PUT of one attribute", function()
        local function frag(name, body, partial)
            return rules.validate_attribute_fragment(name, T.json(body), idx,
                { partial = partial, validator = T.validator, id = T.id("ParkingSpot:1") })
        end
        T.ok(frag("capacity", '{"value":4}', true))
        T.ok(frag("capacity", '{"type":"Property","value":4,"@context":"' .. pub .. '"}', false))
        T.ok(frag("capacity", '{"observedAt":"2026-10-15T10:00:00Z"}', true))
        T.denied(400, frag("capacity", '{"observedAt":"2026-10-15T10:00:00Z"}', false))
        T.denied(400, frag("capacity", '{"value":"x"}', true))
        T.denied(400, frag("colour", '{"value":"red"}', true))
        T.denied(400, frag("capacity", '{"value":1,"@context":"https://evil/c"}', true))
    end)

    T.test("H-6: attribute fragment is checked against the type in the ID, also with @context",
        function()
        local function frag(id, name, body)
            return rules.validate_attribute_fragment(name, T.json(body), idx,
                { partial = true, validator = T.validator, id = id })
        end
        local spot, site = T.id("ParkingSpot:1"), T.id("ParkingSite:1")
        -- `status` is an attribute of ParkingSpot only
        T.ok(frag(spot, "status", '{"value":"free"}'))
        T.denied_m(400, "status is not an attribute of ParkingSite",
            frag(site, "status", '{"value":"free"}'))
        T.denied_m(400, "with @context the ID type is checked too",
            frag(site, "status", '{"value":"free","@context":"' .. pub .. '"}'))
        -- `capacity`: integer >= 0 in ParkingSpot, any integer in ParkingSite
        T.ok(frag(site, "capacity", '{"value":-1}'))
        T.denied(400, frag(spot, "capacity", '{"value":-1}'))
        T.denied_m(400, "unknown type in the ID", frag(T.id("Other:1"), "capacity",
            '{"value":1,"@context":"' .. pub .. '"}'))
        T.denied_m(400, "no type in the ID", frag(T.id("x"), "capacity", '{"value":1}'))
    end)

    T.test("H-6: PATCH /entities/{id}/attrs is checked against the type in the ID", function()
        local function patch(id, body)
            return rules.validate_entity(T.json(body), idx,
                { mode = "partial", path_id = id, validator = T.validator })
        end
        T.ok(patch(T.id("ParkingSpot:1"), '{"status":{"value":"free"}}'))
        T.denied_m(400, "status is not an attribute of ParkingSite",
            patch(T.id("ParkingSite:1"), '{"status":{"value":"free"}}'))
        T.ok(patch(T.id("ParkingSite:1"), '{"capacity":{"value":-1}}'))
        T.denied_m(400, "ParkingSpot capacity has minimum 0",
            patch(T.id("ParkingSpot:1"), '{"capacity":{"value":-1}}'))
    end)

    T.test("batch: valid entities pass, invalid ones become errors (AC-19, AC-18)", function()
        local list = T.json('[{"id":"' .. T.id("ParkingSpot:1") .. '","type":"ParkingSpot",'
            .. '"status":"free"},{"id":"' .. T.id("ParkingSpot:2") .. '","type":"ParkingSpot",'
            .. '"status":"occupied"},{"id":"' .. T.id("ParkingSpot:3") .. '","type":"ParkingSpot",'
            .. '"status":"free","colour":"red"},{"id":"' .. T.id("WeatherObserved:9", OTHER)
            .. '","type":"ParkingSpot","status":"free"}]')
        local valid, ids, errors = rules.split_batch("upsert", list, idx,
            { validator = T.validator })
        T.eq(#valid, 2)
        T.eq(ids, { T.id("ParkingSpot:1"), T.id("ParkingSpot:2") })
        T.eq(#errors, 2)
        T.eq(errors[1].entityId, T.id("ParkingSpot:3"))
        T.ok(errors[1].error.detail:find("colour", 1, true))
        T.eq(errors[2].entityId, T.id("WeatherObserved:9", OTHER))
    end)

    T.test("batch: update needs the prefix but not the type", function()
        local valid, _, errors = rules.split_batch("update", T.json('[{"id":"'
            .. T.id("ParkingSpot:1") .. '","capacity":2},{"id":"' .. T.id("P:1", OTHER)
            .. '","capacity":2}]'), idx, { validator = T.validator })
        T.eq(#valid, 1)
        T.eq(#errors, 1)
    end)

    T.test("batch: delete ids with and without prefix", function()
        local valid, ids, errors = rules.split_batch("delete", T.json('["' .. T.id("A:1")
            .. '","' .. T.id("A:1", OTHER) .. '",42]'), idx, {})
        T.eq(ids, { T.id("A:1") })
        T.eq(#valid, 1)
        T.eq(#errors, 2)
    end)

    local SPOT_CTX = "http://portal-backend:8080/v1/contexts/urn:ds:parking:1.0.0:ParkingSpot"
    local SITE_CTX = "http://portal-backend:8080/v1/contexts/urn:ds:site:1.0.0:ParkingSite"

    T.test("default context: a write without @context gets the context of its type (E4, AC-43)",
        function()
        local e = T.json('{"id":"' .. T.id("ParkingSpot:1") .. '","type":"ParkingSpot"}')
        T.eq(rules.add_default_context(e, idx), true)
        T.eq(e["@context"], SPOT_CTX, "internal form")
        e = T.json('{"id":"' .. T.id("X:1") .. '","type":["ParkingSpot","ParkingSite"]}')
        T.ok(rules.add_default_context(e, idx))
        T.eq(e["@context"], { SPOT_CTX, SITE_CTX })
        -- partial writes: the type comes from the ID in the body or in the path
        e = T.json('{"status":{"value":"free"}}')
        T.ok(rules.add_default_context(e, idx, T.id("ParkingSpot:1")))
        T.eq(e["@context"], SPOT_CTX)
        e = T.json('{"id":"' .. T.id("ParkingSite:7") .. '","capacity":3}')
        T.ok(rules.add_default_context(e, idx))
        T.eq(e["@context"], SITE_CTX)
        -- attribute fragment: its "type" is the attribute type, the ID gives the entity type
        e = T.json('{"type":"Property","value":3}')
        T.ok(rules.add_default_context(e, idx, T.id("ParkingSite:7"), true))
        T.eq(e["@context"], SITE_CTX)
        -- own @context stays
        e = T.json('{"@context":"x","type":"ParkingSpot"}')
        T.eq(rules.add_default_context(e, idx), false)
        T.eq(e["@context"], "x")
    end)

    T.test("default context: unknown type is rejected", function()
        T.denied(400, rules.add_default_context(T.json('{"type":"Weather"}'), idx))
        T.denied(400, rules.add_default_context(T.json('{"status":"free"}'), idx,
            T.id("Weather:1")))
        T.denied(400, rules.add_default_context(T.json('{"status":"free"}'), idx,
            T.id("nocolon")))
        T.denied(400, rules.add_default_context(T.json('{"type":"Property","value":1}'), idx,
            T.id("Weather:1"), true))
        T.eq(rules.type_from_id(T.id("ParkingSpot:a:b"), T.DS), "ParkingSpot")
        T.eq(rules.type_from_id(T.id("ParkingSpot:1", T.OTHER), T.DS), nil)
    end)

    T.test("default context: /attrs requests get a Link header with the type from the ID",
        function()
        local link = rules.default_context_link(idx, T.id("ParkingSpot:1"))
        T.eq(link, rules.link_value(SPOT_CTX), "internal form")
        T.ok(link:find('rel="http://www.w3.org/ns/json-ld#context"', 1, true))
        T.eq(rules.default_context_link(idx, T.id("ParkingSite:a:b")), rules.link_value(SITE_CTX))
        T.denied(400, rules.default_context_link(idx, T.id("Weather:1")))
        T.denied(400, rules.default_context_link(idx, T.id("nocolon")))
        T.denied(400, rules.default_context_link(idx, T.id("ParkingSpot:1", OTHER)))
    end)

    T.test("default context: batch gives each entity its own context (E4)", function()
        local list = T.json('[{"id":"' .. T.id("ParkingSpot:1") .. '","type":"ParkingSpot",'
            .. '"status":"free"},{"id":"' .. T.id("ParkingSite:1") .. '","type":"ParkingSite"},'
            .. '{"@context":"http://api.localhost:9080/v1/datasets/3f6c2a1e-0000-4000-8000-000000000001/parking-api/ngsi-ld/v1/jsonldContexts/urn:ds:site:1.0.0:ParkingSite","id":"'
            .. T.id("ParkingSite:2") .. '","type":"ParkingSite"}]')
        local valid, ids, errors, added = rules.split_batch("upsert", list, idx,
            { key_values = true, validator = T.validator, add_context = true })
        T.eq(#errors, 0, T.show(errors))
        T.eq(#valid, 3)
        T.ok(added)
        T.eq(valid[1]["@context"], SPOT_CTX)
        T.eq(valid[2]["@context"], SITE_CTX)
        T.eq(valid[3]["@context"], "http://api.localhost:9080/v1/datasets/3f6c2a1e-0000-4000-8000-000000000001/parking-api/ngsi-ld/v1/jsonldContexts/urn:ds:site:1.0.0:ParkingSite")
        -- update without type: type from the ID; unknown type -> error entry for that entity
        valid, ids, errors, added = rules.split_batch("update", T.json('[{"id":"'
            .. T.id("ParkingSpot:1") .. '","status":{"value":"free"}},{"id":"'
            .. T.id("Weather:1") .. '","status":{"value":"free"}}]'), idx,
            { validator = T.validator, add_context = true })
        T.eq(#valid, 1)
        T.eq(valid[1]["@context"], SPOT_CTX)
        T.eq(#errors, 1)
        T.eq(errors[1].entityId, T.id("Weather:1"))
        T.eq(ids, { T.id("ParkingSpot:1") })
        -- without add_context (Link header present) nothing is added
        local _
        valid, _, _, added = rules.split_batch("upsert", T.json('[{"id":"'
            .. T.id("ParkingSpot:1") .. '","type":"ParkingSpot","status":"free"}]'), idx,
            { key_values = true, validator = T.validator })
        T.ok(not added)
        T.eq(valid[1]["@context"], nil)
    end)

    T.test("batch result: merge with broker result", function()
        local errs = { rules.batch_error_entry("x", "bad") }
        T.eq(rules.merge_batch_result({ "a" }, 201, { "a" }, {}), nil)
        local st, r = rules.merge_batch_result({ "a", "b" }, 204, nil, errs)
        T.eq(st, 207)
        T.eq(r.success, { "a", "b" })
        T.eq(#r.errors, 1)
        st, r = rules.merge_batch_result({ "a", "b" }, 207, T.json(
            '{"success":["a"],"errors":[{"entityId":"b","error":{"type":"x"}}]}'), errs)
        T.eq(r.success, { "a" })
        T.eq(#r.errors, 2)
        st, r = rules.merge_batch_result({ "a" }, 500, T.json('{"type":"e","title":"t"}'), errs)
        T.eq(#r.success, 0)
        T.eq(#r.errors, 2)
        T.eq(r.errors[1].entityId, "a")
        st, r = rules.merge_batch_result({}, nil, nil, errs)
        T.eq(st, 207)
        T.eq(T.cjson.encode(r.success), "[]")
    end)

    T.test("query body: selectors are limited to the dataset", function()
        local b = rules.scope_query_body(T.json('{"type":"Query","entities":[{"type":"ParkingSpot"},'
            .. '{"id":"' .. id1 .. '"},{"idPattern":"^urn:ngsi-ld:' .. DS .. ':P.*"}]}'), idx)
        T.eq(b.entities[1].idPattern, "^urn:ngsi-ld:" .. DS .. ":.*")
        T.eq(b.entities[2].idPattern, nil)
        T.eq(b.entities[3].idPattern, "^urn:ngsi-ld:" .. DS .. ":(?:P.*)")
        b = rules.scope_query_body(T.json('{"attrs":["status"]}'), idx)
        T.eq(#b.entities, 2)
        T.eq(b.entities[2].type, "ParkingSite")
        T.denied(400, rules.scope_query_body(T.json('{"entities":[{"id":"'
            .. T.id("A:1", OTHER) .. '"}]}'), idx))
        T.denied(400, rules.scope_query_body(T.json('{"entities":[{"idPattern":"^urn:ngsi-ld:'
            .. DS .. ':x|.*"}]}'), idx))
        T.denied(400, rules.scope_query_body(T.json('{"entities":[{"type":"T","ngsi-ld:id":"x"}]}'),
            idx))
        T.denied(400, rules.scope_query_body(T.json('{"entities":[{"type":"T","idpattern":".*"}]}'),
            idx))
        T.denied(400, rules.scope_query_body(T.json('{"entities":[]}'), idx))
        T.denied(400, rules.scope_query_body(T.json('{"csourceInfo":1}'), idx))
    end)

    -- G-5: the same value rules as the Pipeline (ValueSchemas.java).
    local function value_ok(schema, json)
        return rules.check_value(schema, T.json('{"v":' .. json .. '}').v, T.validator)
    end

    T.test("value: format date-time, date and time are checked (G-5)", function()
        local dt = { type = "string", format = "date-time" }
        T.ok(value_ok(dt, '"2026-10-15T10:00:00Z"'))
        T.ok(value_ok(dt, '"2026-10-15T10:00:00.123456789+02:00"'))
        T.ok(value_ok(dt, '"2026-10-15t10:00z"'), "seconds are optional, as in java.time")
        T.ok(value_ok(dt, '"2024-02-29T00:00:00-18:00"'), "leap day")
        T.ok(not value_ok(dt, '"2026-02-29T10:00:00Z"'), "no leap year")
        T.ok(not value_ok(dt, '"2026-04-31T10:00:00Z"'))
        T.ok(not value_ok(dt, '"2026-10-15T10:00:00"'), "offset is required")
        T.ok(not value_ok(dt, '"2026-10-15T24:00:00Z"'))
        T.ok(not value_ok(dt, '"2026-10-15T10:00:60Z"'))
        T.ok(not value_ok(dt, '"2026-10-15T10:00:00.1234567890Z"'), "more than 9 digits")
        T.ok(not value_ok(dt, '"2026-10-15T10:00:00+19:00"'))
        T.ok(not value_ok(dt, '"2026-10-15 10:00:00Z"'))
        T.ok(not value_ok(dt, '"2026-10-15"'))
        T.ok(value_ok({ format = "date-time" }, '5'), "format applies to strings only")
        T.ok(not value_ok(dt, '5'), "the library still checks the type")

        local d = { type = "string", format = "date" }
        T.ok(value_ok(d, '"2026-10-15"'))
        T.ok(value_ok(d, '"2000-02-29"'))
        T.ok(not value_ok(d, '"1900-02-29"'))
        T.ok(not value_ok(d, '"2026-13-01"'))
        T.ok(not value_ok(d, '"2026-10-15T10:00:00Z"'))
        T.ok(not value_ok(d, '"26-10-15"'))

        local t = { type = "string", format = "time" }
        T.ok(value_ok(t, '"10:00:00Z"'))
        T.ok(value_ok(t, '"10:00+01:00"'))
        T.ok(value_ok(t, '"23:59:59.5-05:30"'))
        T.ok(not value_ok(t, '"10:00:00"'), "offset is required")
        T.ok(not value_ok(t, '"25:00:00Z"'))

        T.ok(value_ok({ type = "string", format = "email" }, '"not checked"'),
            "other formats are annotations only, as in the Pipeline")
        T.ok(not value_ok({ type = "object", properties = { at = dt } }, '{"at":"x"}'),
            "nested in properties")
        T.ok(not value_ok({ type = "array", items = d }, '["2026-10-15","x"]'), "nested in items")
    end)

    T.test("value: [] is only an array and {} only an object (G-5)", function()
        local obj, arr = { type = "object" }, { type = "array" }
        T.ok(value_ok(obj, '{}'))
        T.ok(not value_ok(obj, '[]'))
        T.ok(value_ok(arr, '[]'))
        T.ok(not value_ok(arr, '{}'))
        T.ok(value_ok({ type = { "array", "null" } }, '[]'))
        T.ok(not value_ok({ type = { "array", "null" } }, '{}'))
        T.ok(not value_ok({ type = "object", properties = { list = arr } }, '{"list":{}}'))
        T.ok(not value_ok({ type = "object", additionalProperties = obj }, '{"a":[]}'))
        T.ok(not value_ok({ type = "array", items = obj }, '[{},[]]'))
        T.ok(not value_ok({ type = "string" }, '[]'), "the library still checks other types")
    end)

    T.test("entity: format and empty array are checked in a write (G-5)", function()
        local conf = T.json(T.cjson.encode(T.conf))
        conf.entity_types[2].attributes.openedAt = "Property"
        conf.entity_types[2].attributes.tags = "Property"
        conf.entity_types[2].value_schemas.openedAt = { type = "string", format = "date-time" }
        conf.entity_types[2].value_schemas.tags = { type = "object" }
        local ix = rules.build_index(conf)
        local site = T.id("ParkingSite:9")
        local function write(attrs)
            return rules.validate_entity(T.json('{"id":"' .. site .. '","type":"ParkingSite",'
                .. attrs .. '}'), ix, { mode = "create", validator = T.validator })
        end
        T.ok(write('"openedAt":{"type":"Property","value":"2026-10-15T10:00:00Z"}'))
        T.denied(400, write('"openedAt":{"type":"Property","value":"2026-10-15"}'))
        T.ok(write('"tags":{"type":"Property","value":{}}'))
        T.denied(400, write('"tags":{"type":"Property","value":[]}'))
    end)
end
