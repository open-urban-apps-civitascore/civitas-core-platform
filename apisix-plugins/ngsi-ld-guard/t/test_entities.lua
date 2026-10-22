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

    -- D10: OPA decides the Dataset in the ID, the types, the type part of the ID and the
    -- attributes (Rego test_create_entity_*, test_entity_id_*, test_undeclared_attribute_denied).
    -- The plugin checks the form and the values and sends the facts.
    T.test("entity: the ID is a fact; OPA decides the Dataset (AC-17, AC-18)", function()
        local f = create('{"id":"urn:ngsi-ld:ParkingSpot:43","type":"ParkingSpot","status":"free"}')
        T.eq(f.id, "urn:ngsi-ld:ParkingSpot:43")
        T.eq(f.ref_id, f.id)
        f = create('{"id":"' .. T.id("ParkingSpot:1", OTHER) .. '","type":"ParkingSpot",'
            .. '"status":"free"}')
        T.eq(f.id, T.id("ParkingSpot:1", OTHER))
        -- a create needs an ID, and an ID is a string (form)
        T.denied(400, create('{"type":"ParkingSpot","status":"free"}'))
        T.denied(400, create('{"id":5,"type":"ParkingSpot","status":"free"}'))
    end)

    T.test("entity: body ID must equal the path ID", function()
        T.ok(create('{"id":"' .. id1 .. '","status":"free"}', { mode = "partial", path_id = id1 }))
        T.denied(400, create('{"id":"' .. T.id("ParkingSpot:2") .. '","status":"free"}',
            { mode = "partial", path_id = id1 }))
    end)

    T.test("entity: the types are facts; OPA decides them", function()
        T.eq(create('{"id":"' .. id1 .. '","type":["ParkingSpot","ParkingSite"],"status":"free"}')
            .types, { "ParkingSpot", "ParkingSite" })
        T.eq(create('{"id":"' .. id1 .. '","type":"WeatherObserved","status":"free"}').types,
            { "WeatherObserved" })
        T.eq(create('{"id":"' .. id1 .. '","type":"https://smartdatamodels.org/ParkingSpot",'
            .. '"status":"free"}').types, { "https://smartdatamodels.org/ParkingSpot" })
        -- form: a create needs a type, a type is a string or a non-empty list of strings
        T.denied(400, create('{"id":"' .. id1 .. '","status":"free"}'))
        T.denied(400, create('{"id":"' .. id1 .. '","type":[],"status":"free"}'))
        T.denied(400, create('{"id":"' .. id1 .. '","type":["ParkingSpot",1],"status":"free"}'))
    end)

    T.test("entity: the ID that names the type is a fact (G-3, H-6)", function()
        T.eq(create('{"status":"free"}', { mode = "partial", path_id = id1 }).ref_id, id1)
        local f = create('{"id":"' .. T.id("Evil:1") .. '","type":"ParkingSpot","status":"free"}')
        T.eq(f.ref_id, T.id("Evil:1"))
        T.eq(f.types, { "ParkingSpot" })
        T.eq(rules.id_type(T.id("ParkingSpot:a:b")), "ParkingSpot")
        T.eq(rules.id_type(T.id("1")), nil)
        T.eq(rules.id_type(T.id("ParkingSpot:1", OTHER)), "ParkingSpot")
        T.eq(rules.id_type("urn:ngsi-ld:ParkingSpot"), nil)
    end)

    T.test("entity: every attribute name is a fact; an undeclared one is not validated", function()
        local f = create('{"id":"' .. id1 .. '","type":"ParkingSpot","status":"free",'
            .. '"colour":{"weird":1},"address":"x","createdAt":"x"}')
        T.eq(f.attributes, { "address", "colour", "createdAt", "status" })
        -- location is declared for ParkingSpot only; for ParkingSite OPA rejects it
        f = create('{"id":"' .. T.id("ParkingSite:1")
            .. '","type":"ParkingSite","location":{"type":"Point","coordinates":[1,2]}}')
        T.eq(f.attributes, { "location" })
        T.eq(T.cjson.encode(create('{"id":"' .. T.id("ParkingSite:1") .. '","type":"ParkingSite"}')
            .attributes), "[]")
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

    T.test("entity: the @context URLs are facts; prefixed keys are blocked", function()
        T.eq(create('{"id":"' .. id1 .. '","type":"ParkingSpot","status":"free",'
            .. '"@context":"https://evil.example/c.jsonld"}').contexts,
            { "https://evil.example/c.jsonld" })
        T.denied(400, create('{"id":"' .. id1 .. '","type":"ParkingSpot","status":"free",'
            .. '"@context":{"status":"https://evil.example/s"}}'))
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
        -- an undeclared attribute and a foreign @context are facts for OPA
        local f = frag("colour", '{"value":"red"}', true)
        T.eq(f.attributes, { "colour" })
        T.eq(f.ref_id, T.id("ParkingSpot:1"))
        T.eq(frag("capacity", '{"value":1,"@context":"https://evil/c"}', true).contexts,
            { "https://evil/c" })
    end)

    T.test("H-6: attribute fragment is validated against the type in the ID, also with @context",
        function()
        local function frag(id, name, body)
            return rules.validate_attribute_fragment(name, T.json(body), idx,
                { partial = true, validator = T.validator, id = id })
        end
        local spot, site = T.id("ParkingSpot:1"), T.id("ParkingSite:1")
        T.ok(frag(spot, "status", '{"value":"free"}'))
        -- `status` is an attribute of ParkingSpot only: OPA rejects it for the ID of a
        -- ParkingSite (Rego test_fragment_checked_against_type_in_path)
        local f = frag(site, "status", '{"value":"free","@context":"' .. pub .. '"}')
        T.eq(f.ref_id, site)
        T.eq(f.attributes, { "status" })
        -- `capacity`: integer >= 0 in ParkingSpot, any integer in ParkingSite
        T.ok(frag(site, "capacity", '{"value":-1}'))
        T.denied(400, frag(spot, "capacity", '{"value":-1}'))
        T.eq(frag(T.id("Other:1"), "capacity", '{"value":1}').ref_id, T.id("Other:1"))
        T.eq(frag(T.id("x"), "capacity", '{"value":1}').ref_id, T.id("x"))
    end)

    T.test("H-6: PATCH /entities/{id}/attrs is validated against the type in the ID", function()
        local function patch(id, body)
            return rules.validate_entity(T.json(body), idx,
                { mode = "partial", path_id = id, validator = T.validator })
        end
        T.ok(patch(T.id("ParkingSpot:1"), '{"status":{"value":"free"}}'))
        local f = patch(T.id("ParkingSite:1"), '{"status":{"value":"free"}}')
        T.eq(f.ref_id, T.id("ParkingSite:1"))
        T.eq(f.types, nil)
        T.eq(f.attributes, { "status" })
        T.ok(patch(T.id("ParkingSite:1"), '{"capacity":{"value":-1}}'))
        T.denied_m(400, "ParkingSpot capacity has minimum 0",
            patch(T.id("ParkingSpot:1"), '{"capacity":{"value":-1}}'))
    end)

    T.test("batch: form errors are errors, the facts go to OPA, its denials are errors (AC-19)",
        function()
        local list = T.json('[{"id":"' .. T.id("ParkingSpot:1") .. '","type":"ParkingSpot",'
            .. '"status":"free"},{"id":"' .. T.id("ParkingSpot:2") .. '","type":"ParkingSpot",'
            .. '"status":"occupied"},{"id":"' .. T.id("ParkingSpot:3") .. '","type":"ParkingSpot",'
            .. '"status":"free","colour":"red"},{"id":"' .. T.id("WeatherObserved:9", OTHER)
            .. '","type":"ParkingSpot","status":"free"},{"id":"' .. T.id("ParkingSpot:5")
            .. '","type":"ParkingSpot","status":"broken"}]')
        local p = rules.batch_facts("upsert", list, idx, { validator = T.validator })
        T.eq(#p.entries, 4)
        T.eq(#p.errors, 1, "the invalid value is a form error")
        T.eq(p.errors[1].entityId, T.id("ParkingSpot:5"))
        local facts = rules.batch_entity_facts(p)
        T.eq(facts[3].attributes, { "colour", "status" })
        T.eq(facts[4].id, T.id("WeatherObserved:9", OTHER))
        -- OPA denies the entries 2 and 3 (index from 0, as in the OPA input)
        local valid, ids, errors = rules.batch_apply(p, {
            ["2"] = "attribute colour is not defined for this dataset",
            ["3"] = "the entity ID must start with x",
        }, idx, {})
        T.eq(#valid, 2)
        T.eq(ids, { T.id("ParkingSpot:1"), T.id("ParkingSpot:2") })
        T.eq(#errors, 3)
        T.eq(errors[2].entityId, T.id("ParkingSpot:3"))
        T.ok(errors[2].error.detail:find("colour", 1, true))
        T.eq(errors[3].entityId, T.id("WeatherObserved:9", OTHER))
    end)

    T.test("batch: update needs an ID but no type", function()
        local p = rules.batch_facts("update", T.json('[{"id":"'
            .. T.id("ParkingSpot:1") .. '","capacity":2},{"capacity":2}]'), idx,
            { validator = T.validator })
        T.eq(#p.entries, 1)
        T.eq(p.entries[1].fact.types, nil)
        T.eq(#p.errors, 1)
    end)

    T.test("batch: delete IDs are facts; other values are errors", function()
        local p = rules.batch_facts("delete", T.json('["' .. T.id("A:1")
            .. '","' .. T.id("A:1", OTHER) .. '",42]'), idx, {})
        T.eq(#p.entries, 2)
        T.eq(rules.batch_entity_facts(p)[2].id, T.id("A:1", OTHER))
        T.eq(#p.errors, 1)
        local valid, ids, errors = rules.batch_apply(p, { ["1"] = "foreign" }, idx, {})
        T.eq(ids, { T.id("A:1") })
        T.eq(#valid, 1)
        T.eq(#errors, 2)
    end)

    local SPOT_CTX = "http://civitas-ngsild-contexts:8080/3f6c2a1e-0000-4000-8000-000000000001/urn:ds:parking:1.0.0:ParkingSpot"
    local SITE_CTX = "http://civitas-ngsild-contexts:8080/3f6c2a1e-0000-4000-8000-000000000001/urn:ds:site:1.0.0:ParkingSite"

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

    T.test("default context: unknown type is rejected (fail closed after OPA)", function()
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
        local function split(op, items, add_context, key_values)
            local p = rules.batch_facts(op, items, idx,
                { key_values = key_values, validator = T.validator })
            return rules.batch_apply(p, {}, idx, { add_context = add_context })
        end
        local valid, ids, errors, added = split("upsert", list, true, true)
        T.eq(#errors, 0, T.show(errors))
        T.eq(#valid, 3)
        T.ok(added)
        T.eq(valid[1]["@context"], SPOT_CTX)
        T.eq(valid[2]["@context"], SITE_CTX)
        T.eq(valid[3]["@context"], "http://api.localhost:9080/v1/datasets/3f6c2a1e-0000-4000-8000-000000000001/parking-api/ngsi-ld/v1/jsonldContexts/urn:ds:site:1.0.0:ParkingSite")
        -- update without type: type from the ID; an unknown type (which OPA denies first) is an
        -- error entry for that entity
        valid, ids, errors, added = split("update", T.json('[{"id":"'
            .. T.id("ParkingSpot:1") .. '","status":{"value":"free"}},{"id":"'
            .. T.id("Weather:1") .. '","status":{"value":"free"}}]'), true)
        T.eq(#valid, 1)
        T.eq(valid[1]["@context"], SPOT_CTX)
        T.eq(#errors, 1)
        T.eq(errors[1].entityId, T.id("Weather:1"))
        T.eq(ids, { T.id("ParkingSpot:1") })
        -- without add_context (Link header present) nothing is added
        local _
        valid, _, _, added = split("upsert", T.json('[{"id":"'
            .. T.id("ParkingSpot:1") .. '","type":"ParkingSpot","status":"free"}]'), false, true)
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

    T.test("query body: selector facts, then the selectors are limited to the dataset", function()
        local function scoped(json)
            local body = T.json(json)
            local facts, st, r = rules.query_body_facts(body)
            if not facts then
                return nil, st, r
            end
            return rules.apply_query_body(body, idx, facts), facts
        end
        local b, f = scoped('{"type":"Query","entities":[{"type":"ParkingSpot"},'
            .. '{"id":"' .. id1 .. '"},{"idPattern":"^urn:ngsi-ld:' .. DS .. ':P.*"}]}')
        T.eq(b.entities[1].idPattern, "^urn:ngsi-ld:" .. DS .. ":.*")
        T.eq(b.entities[2].idPattern, nil)
        T.eq(b.entities[3].idPattern, "^urn:ngsi-ld:" .. DS .. ":(?:P.*)")
        T.eq(f.ids, { id1 })
        T.eq(f.id_patterns, { "urn:ngsi-ld:" .. DS .. ":P" })
        b = scoped('{"attrs":["status"]}')
        T.eq(#b.entities, 2)
        T.eq(b.entities[2].type, "ParkingSite")
        -- foreign IDs and contexts are facts (OPA denies them)
        local _
        _, f = scoped('{"entities":[{"id":"' .. T.id("A:1", OTHER) .. '"}],'
            .. '"@context":"https://evil/c"}')
        T.eq(f.ids, { T.id("A:1", OTHER) })
        T.eq(f.contexts, { "https://evil/c" })
        T.denied(400, scoped('{"entities":[{"idPattern":"^urn:ngsi-ld:' .. DS .. ':x|.*"}]}'))
        T.denied(400, scoped('{"entities":[{"type":"T","ngsi-ld:id":"x"}]}'))
        T.denied(400, scoped('{"entities":[{"type":"T","idpattern":".*"}]}'))
        T.denied(400, scoped('{"entities":[{"id":5}]}'))
        T.denied(400, scoped('{"entities":[]}'))
        T.denied(400, scoped('{"csourceInfo":1}'))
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
