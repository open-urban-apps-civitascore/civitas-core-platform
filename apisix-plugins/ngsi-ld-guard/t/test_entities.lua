--
-- SPDX-License-Identifier: EUPL-1.2
-- Copyright (c) 2026 Civitas Connect e. V. and others.
--

-- Writes: payload forms, value validation, IDs, batches (AC-14, AC-17 to AC-20).
return function(T)
    local rules, idx = T.rules, T.idx
    local pub = "http://api.localhost:9080/v1/datasets/3f6c2a1e-0000-4000-8000-000000000001/parking-api/ngsi-ld/v1/jsonldContexts/urn:ds:parking:1.0.0:ParkingSpot"

    local function create(body, opts)
        opts = opts or {}
        return rules.validate_entity(T.json(body), idx, {
            mode = opts.mode or "create", path_id = opts.path_id,
            key_values = opts.key_values,
            validator = T.validator,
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

    -- The plugin checks the form, the values and the closed world of the Dataset (types,
    -- attributes, @context). The broker tenant keeps the Datasets apart, so any entity ID is allowed.
    T.test("entity: any URI is an ID (AC-17)", function()
        local f = create('{"id":"urn:ngsi-ld:ParkingSpot:43","type":"ParkingSpot","status":"free"}')
        T.eq(f.id, "urn:ngsi-ld:ParkingSpot:43")
        T.eq(create('{"id":"https://example.org/spot/1","type":"ParkingSpot","status":"free"}').id,
            "https://example.org/spot/1")
        -- a create needs an ID, and an ID is a string (form)
        T.denied(400, create('{"type":"ParkingSpot","status":"free"}'))
        T.denied(400, create('{"id":5,"type":"ParkingSpot","status":"free"}'))
    end)

    T.test("entity: body ID must equal the path ID", function()
        T.ok(create('{"id":"' .. id1 .. '","status":"free"}', { mode = "partial", path_id = id1 }))
        T.denied(400, create('{"id":"' .. T.id("ParkingSpot:2") .. '","status":"free"}',
            { mode = "partial", path_id = id1 }))
    end)

    T.test("entity: only the entity types of the Dataset (AC-14)", function()
        T.eq(create('{"id":"' .. id1 .. '","type":["ParkingSpot","ParkingSite"],"status":"free"}')
            .types, { "ParkingSpot", "ParkingSite" })
        local f, st, reason = create('{"id":"' .. id1 .. '","type":"WeatherObserved","status":"free"}')
        T.denied(400, f, st, reason)
        T.eq(reason, "entity type WeatherObserved is not a type of this dataset")
        T.denied(400, create('{"id":"' .. id1 .. '","type":"https://smartdatamodels.org/ParkingSpot",'
            .. '"status":"free"}'))
        -- form: a create needs a type, a type is a string or a non-empty list of strings
        T.denied(400, create('{"id":"' .. id1 .. '","status":"free"}'))
        T.denied(400, create('{"id":"' .. id1 .. '","type":[],"status":"free"}'))
        T.denied(400, create('{"id":"' .. id1 .. '","type":["ParkingSpot",1],"status":"free"}'))
    end)
    T.test("entity: a fragment without type is checked against all types of the Dataset",
        function()
        local function patch(body)
            return create(body, { mode = "partial", path_id = id1 })
        end
        T.eq(patch('{"status":"free"}').types, nil)
        T.denied(400, patch('{"status":"broken"}'))
        -- capacity: integer >= 0 in ParkingSpot, any integer in ParkingSite; one type is enough
        T.ok(patch('{"capacity":-1}'))
        T.denied(400, patch('{"capacity":"x"}'))
        T.denied(400, patch('{"colour":"red"}'))
        -- the types of the body count
        T.eq(create('{"type":"ParkingSite","capacity":-1}', { mode = "partial", path_id = id1 }).types,
            { "ParkingSite" })
        T.denied(400, create('{"type":"ParkingSpot","capacity":-1}',
            { mode = "partial", path_id = id1 }))
    end)

    local site_pub = "http://api.localhost:9080/v1/datasets/3f6c2a1e-0000-4000-8000-000000000001/parking-api/ngsi-ld/v1/jsonldContexts/urn:ds:site:1.0.0:ParkingSite"
    local core = T.conf.core_context

    -- validate_entity and check_contexts as the plugin calls them for a write.
    local function write(body, opts)
        opts = opts or {}
        local fact, st, reason = rules.validate_entity(T.json(body), idx, {
            mode = opts.mode or "create", path_id = opts.path_id, validator = T.validator,
            link_url = opts.link,
        })
        if not fact then
            return nil, st, reason
        end
        local ok
        ok, st, reason = rules.check_contexts(fact, idx, opts.link)
        if not ok then
            return nil, st, reason
        end
        return fact
    end

    T.test("entity: a fragment without type is checked against the types of its @context", function()
        local partial = { mode = "partial", path_id = id1 }
        -- capacity: integer >= 0 in ParkingSpot, any integer in ParkingSite; the broker stores it
        -- under the term of the context of the request
        T.denied(400, write('{"capacity":-1,"@context":"' .. pub .. '"}', partial))
        T.ok(write('{"capacity":-1,"@context":"' .. site_pub .. '"}', partial))
        T.ok(write('{"capacity":-1}', { mode = "partial", path_id = id1, link = site_pub }))
        T.denied(400, write('{"capacity":-1}', { mode = "partial", path_id = id1, link = pub }))
    end)

    T.test("entity: the contexts of a write define its type and every attribute (closed world)",
        function()
        local spot = '"id":"' .. id1 .. '","type":"ParkingSpot","status":{"value":"free"}'
        -- only the core context, or the context of another type: the broker would use the
        -- default vocabulary
        local _, st, reason = write('{' .. spot .. ',"@context":"' .. core .. '"}')
        T.eq(st, 400)
        T.ok(reason:find("does not define the entity type ParkingSpot", 1, true), reason)
        T.denied(400, write('{' .. spot .. '}', { link = site_pub }))
        T.denied(400, write('{' .. spot .. '}', { link = core }))
        -- the own context, also together with the core context or the Link header
        T.ok(write('{' .. spot .. ',"@context":["' .. pub .. '","' .. core .. '"]}'))
        T.ok(write('{' .. spot .. '}', { link = pub }))
        -- without any context the plugin adds the context of the type
        T.ok(write('{' .. spot .. '}'))
        -- a fragment without type: the context of a type that declares the attribute
        local partial = { mode = "partial", path_id = id1 }
        T.denied(400, write('{"address":{"value":"Main St 1"},"@context":"' .. pub .. '"}', partial))
        T.ok(write('{"address":{"value":"Main St 1"},"@context":"' .. site_pub .. '"}', partial))
        T.denied(400, write('{"status":{"value":"free"},"@context":"' .. core .. '"}', partial))
        -- the contexts in one place: the broker expands the write with one of them
        _, st, reason = write('{' .. spot .. ',"@context":"' .. core .. '"}', { link = pub })
        T.eq(st, 400)
        T.ok(reason:find("either in the body or as a Link header", 1, true), reason)
        T.denied(400, write('{' .. spot .. ',"@context":"' .. pub .. '"}', { link = pub }))
        T.denied(400, rules.validate_attribute_fragment("status",
            T.json('{"value":"free","@context":"' .. pub .. '"}'), idx,
            { partial = true, validator = T.validator, link_url = pub }))
        T.denied(400, rules.batch_facts("upsert", T.json('[{' .. spot .. ',"@context":"' .. pub
            .. '"}]'), { idx = idx, validator = T.validator, link_url = pub }))
    end)

    T.test("entity: objectType names a type of the Dataset that the contexts define (join)",
        function()
        local site_ref = '"refParkingSite":{"type":"Relationship","object":"'
            .. T.id("ParkingSite:1") .. '","objectType":%s}'
        local function spot(object_type, ctx)
            return '{"id":"' .. id1 .. '","type":"ParkingSpot","status":{"value":"free"},'
                .. site_ref:format(object_type) .. (ctx and (',"@context":' .. ctx) or '') .. '}'
        end
        local both = '["' .. pub .. '","' .. site_pub .. '"]'
        local fact = write(spot('"ParkingSite"', both))
        T.ok(fact)
        T.eq(fact.object_types, { "ParkingSite" })
        T.ok(write(spot('["ParkingSite"]', both)))
        -- the context of ParkingSpot alone does not define ParkingSite: no join would follow it
        local _, st, reason = write(spot('"ParkingSite"', '"' .. pub .. '"'))
        T.eq(st, 400)
        T.ok(reason:find("ParkingSite of objectType", 1, true), reason)
        T.denied_m(400, "the added context is the one of ParkingSpot", write(spot('"ParkingSite"')))
        -- the own type is defined by the own context
        T.ok(write(spot('"ParkingSpot"', '"' .. pub .. '"')))
        T.ok(write(spot('"ParkingSpot"')))
        -- a later context redefines the names it shares with an earlier one (JSON-LD): the
        -- context of the entity type must define its attributes, so it comes after the other
        local with_capacity = '{"id":"' .. id1 .. '","type":"ParkingSpot","status":{"value":"free"},'
            .. '"capacity":{"value":3},' .. site_ref:format('"ParkingSite"') .. ',"@context":%s}'
        _, st, reason = write(with_capacity:format(both))
        T.eq(st, 400, "capacity would expand with the context of ParkingSite")
        T.ok(reason:find("capacity", 1, true), reason)
        T.ok(write(with_capacity:format('["' .. site_pub .. '","' .. pub .. '"]')))
        -- not a type of the Dataset, not a name, or not on a link
        T.denied(400, write(spot('"Device"', both)))
        T.denied(400, write(spot('1', both)))
        T.denied(400, write(spot('[]', both)))
        T.denied(400, write('{"id":"' .. id1 .. '","type":"ParkingSpot","status":{"value":"free",'
            .. '"objectType":"ParkingSite"},"@context":' .. both .. '}'))
    end)


    T.test("entity: only declared attributes of the types (AC-15)", function()
        local f = create('{"id":"' .. id1 .. '","type":"ParkingSpot","status":"free","capacity":2}')
        T.eq(f.attributes, { "capacity", "status" })
        local _, st, reason = create('{"id":"' .. id1 .. '","type":"ParkingSpot","status":"free",'
            .. '"colour":{"weird":1},"address":"x"}')
        T.eq(st, 400)
        T.eq(reason, "attribute address is not defined for this dataset", "first in name order")
        -- location is declared for ParkingSpot only
        T.denied(400, create('{"id":"' .. T.id("ParkingSite:1")
            .. '","type":"ParkingSite","location":{"type":"Point","coordinates":[1,2]}}'))
        T.eq(T.cjson.encode(create('{"id":"' .. T.id("ParkingSite:1") .. '","type":"ParkingSite"}')
            .attributes), "[]")
        -- a fragment without type: declared for any type of the Dataset
        T.ok(create('{"address":"x"}', { mode = "partial", path_id = id1 }))
        T.denied(400, create('{"colour":"x"}', { mode = "partial", path_id = id1 }))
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

    T.test("entity: only @context documents of the Dataset; prefixed keys are blocked", function()
        T.eq(create('{"id":"' .. id1 .. '","type":"ParkingSpot","status":"free",'
            .. '"@context":"' .. pub .. '"}').contexts, { pub })
        local _, st, reason = create('{"id":"' .. id1 .. '","type":"ParkingSpot","status":"free",'
            .. '"@context":"https://evil.example/c.jsonld"}')
        T.eq(st, 400)
        T.eq(reason, "@context is not a context of this dataset")
        T.denied(400, create('{"id":"' .. id1 .. '","type":"ParkingSpot","status":"free",'
            .. '"@context":{"status":"https://evil.example/s"}}'))
        T.denied(400, create('{"id":"' .. id1 .. '","type":"ParkingSpot","status":"free",'
            .. '"ngsi-ld:capacity":{"value":1}}'))
        T.denied(400, create('{"id":"' .. id1 .. '","@id":"' .. T.id("X:1")
            .. '","type":"ParkingSpot","status":"free"}'))
    end)

    local spot_types, site_types = { "ParkingSpot" }, { "ParkingSite" }

    T.test("attribute fragment: PATCH and PUT of one attribute", function()
        local function frag(name, body, partial)
            return rules.validate_attribute_fragment(name, T.json(body), idx,
                { partial = partial, validator = T.validator })
        end
        T.ok(frag("capacity", '{"value":4}', true))
        T.ok(frag("capacity", '{"type":"Property","value":4,"@context":"' .. pub .. '"}', false))
        T.ok(frag("capacity", '{"observedAt":"2026-10-15T10:00:00Z"}', true))
        T.denied(400, frag("capacity", '{"observedAt":"2026-10-15T10:00:00Z"}', false))
        T.denied(400, frag("capacity", '{"value":"x"}', true))
        -- an undeclared attribute and a foreign @context are rejected
        local f = frag("capacity", '{"value":4}', true)
        T.eq(f.attributes, { "capacity" })
        T.eq(f.types, {})
        T.denied(400, frag("colour", '{"value":"red"}', true))
        T.denied(400, frag("capacity", '{"value":1,"@context":"https://evil/c"}', true))
        -- the client sends the standard fragment; the plugin adds the attribute name as key
        T.denied(400, frag("capacity", '{"capacity":{"type":"Property","value":4}}', false))
    end)

    T.test("attribute fragment: checked against all types of the Dataset", function()
        local function frag(name, body)
            return rules.validate_attribute_fragment(name, T.json(body), idx,
                { partial = true, validator = T.validator })
        end
        T.ok(frag("status", '{"value":"free","@context":"' .. pub .. '"}'))
        T.denied(400, frag("status", '{"value":"broken"}'))
        -- capacity: integer >= 0 in ParkingSpot, any integer in ParkingSite
        T.ok(frag("capacity", '{"value":-1}'))
        T.ok(frag("address", '{"value":"Main Street 1"}'))
    end)

    T.test("attribute fragment: objectType names a type of the Dataset that the contexts define",
        function()
        -- validate_attribute_fragment and check_contexts as the plugin calls them for one attribute.
        local function frag(object_type, ctx)
            local body = '{"type":"Relationship","object":"' .. T.id("ParkingSite:1")
                .. '","objectType":' .. object_type .. ',"@context":' .. ctx .. '}'
            local fact, st, reason = rules.validate_attribute_fragment("refParkingSite",
                T.json(body), idx, { validator = T.validator })
            if not fact then
                return nil, st, reason
            end
            local ok
            ok, st, reason = rules.check_contexts(fact, idx)
            if not ok then
                return nil, st, reason
            end
            return fact
        end
        local both = '["' .. site_pub .. '","' .. pub .. '"]'
        local fact = frag('"ParkingSite"', both)
        T.ok(fact)
        T.eq(fact.object_types, { "ParkingSite" })
        local _, st, reason = frag('"ParkingSite"', '"' .. pub .. '"')
        T.eq(st, 400)
        T.ok(reason:find("ParkingSite of objectType", 1, true), reason)
        T.denied(400, frag('"Device"', both))
    end)

    T.test("batch: every entry is checked (AC-19)", function()
        local list = T.json('[{"id":"' .. T.id("ParkingSpot:1") .. '","type":"ParkingSpot",'
            .. '"status":"free"},{"id":"' .. T.id("ParkingSite:3") .. '","type":"ParkingSite",'
            .. '"capacity":-4}]')
        local facts = rules.batch_facts("upsert", list, { idx = idx, validator = T.validator })
        T.eq(#facts, 2)
        T.eq(facts[2].attributes, { "capacity" })
        T.eq(facts[2].types, { "ParkingSite" })
        list = T.json('[{"id":"' .. T.id("ParkingSpot:1") .. '","type":"ParkingSpot",'
            .. '"status":"free","colour":"red"}]')
        local _, st, reason = rules.batch_facts("upsert", list, { idx = idx, validator = T.validator })
        T.eq(st, 400)
        T.eq(reason, "entry 1: attribute colour is not defined for this dataset")
    end)

    T.test("batch: one invalid entry rejects the whole batch", function()
        local list = T.json('[{"id":"' .. T.id("ParkingSpot:1") .. '","type":"ParkingSpot",'
            .. '"status":"free"},{"id":"' .. T.id("ParkingSpot:5") .. '","type":"ParkingSpot",'
            .. '"status":"broken"}]')
        local facts, st, reason = rules.batch_facts("upsert", list,
            { idx = idx, validator = T.validator })
        T.denied(400, facts, st, reason)
        T.ok(reason:find("entry 2", 1, true), reason)
    end)

    T.test("batch: the contexts of each entry define its type and attributes", function()
        local opts = { idx = idx, validator = T.validator }
        local spot = '{"id":"' .. T.id("ParkingSpot:1") .. '","type":"ParkingSpot","status":"free"'
        local site = '{"id":"' .. T.id("ParkingSite:3") .. '","type":"ParkingSite","capacity":4'
        T.ok(rules.batch_facts("upsert", T.json('[' .. spot .. ',"@context":"' .. pub .. '"},'
            .. site .. ',"@context":"' .. site_pub .. '"}]'), opts))
        -- one entry with only the core context
        local facts, st, reason = rules.batch_facts("upsert", T.json('[' .. spot .. ',"@context":"'
            .. pub .. '"},' .. site .. ',"@context":"' .. core .. '"}]'), opts)
        T.denied(400, facts, st, reason)
        T.ok(reason:find("entry 2", 1, true), reason)
        -- one Link header for two types defines only one of them
        facts, st, reason = rules.batch_facts("upsert", T.json('[' .. spot .. '},' .. site .. '}]'),
            { idx = idx, validator = T.validator, link_url = pub })
        T.denied(400, facts, st, reason)
        T.ok(reason:find("entry 2", 1, true), reason)
    end)

    T.test("batch: update needs an ID and a type", function()
        T.ok(rules.batch_facts("update", T.json('[{"id":"' .. T.id("ParkingSpot:1")
            .. '","type":"ParkingSpot","capacity":2}]'), { idx = idx, validator = T.validator }))
        T.denied_m(400, "no type", rules.batch_facts("update", T.json('[{"id":"'
            .. T.id("ParkingSpot:1") .. '","capacity":2}]'), { idx = idx, validator = T.validator }))
        T.denied_m(400, "no id", rules.batch_facts("update",
            T.json('[{"type":"ParkingSpot","capacity":2}]'), { idx = idx, validator = T.validator }))
    end)

    T.test("batch: delete is a list of IDs without facts", function()
        T.eq(rules.batch_facts("delete", T.json('["' .. T.id("A:1") .. '","' .. T.id("A:2")
            .. '"]'), { idx = idx }), {})
        T.denied(400, rules.batch_facts("delete", T.json('["' .. T.id("A:1") .. '",42]'),
            { idx = idx }))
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
        -- partial writes: the types of the body facts
        e = T.json('{"status":{"value":"free"}}')
        T.ok(rules.add_default_context(e, idx, spot_types))
        T.eq(e["@context"], SPOT_CTX)
        -- attribute fragment: its "type" is the attribute type, not an entity type
        e = T.json('{"type":"Property","value":3}')
        T.ok(rules.add_default_context(e, idx, site_types, true))
        T.eq(e["@context"], SITE_CTX)
        -- own @context stays
        e = T.json('{"@context":"x","type":"ParkingSpot"}')
        T.eq(rules.add_default_context(e, idx), false)
        T.eq(e["@context"], "x")
    end)

    T.test("default context: unknown or missing type is rejected",
        function()
        T.denied(400, rules.add_default_context(T.json('{"type":"Weather"}'), idx))
        T.denied(400, rules.add_default_context(T.json('{"status":"free"}'), idx, { "Weather" }))
        T.denied(400, rules.add_default_context(T.json('{"status":"free"}'), idx))
        T.denied(400, rules.add_default_context(T.json('{"type":"Property","value":1}'), idx,
            nil, true))
    end)

    T.test("default context: a Dataset with one type gives its context to writes without type",
        function()
        local conf = {}
        for k, v in pairs(T.conf) do
            conf[k] = v
        end
        conf.entity_types = { T.conf.entity_types[1] }
        local one = rules.build_index(conf)
        T.eq(rules.default_context_link(one), rules.link_value(SPOT_CTX))
        local e = T.json('{"status":{"value":"free"}}')
        T.ok(rules.add_default_context(e, one))
        T.eq(e["@context"], SPOT_CTX)
        e = T.json('{"type":"Property","value":3}')
        T.ok(rules.add_default_context(e, one, nil, true))
        T.eq(e["@context"], SPOT_CTX)
    end)

    T.test("default context: /attrs requests get a Link header with the type", function()
        local link = rules.default_context_link(idx, spot_types)
        T.eq(link, rules.link_value(SPOT_CTX), "internal form")
        T.ok(link:find('rel="http://www.w3.org/ns/json-ld#context"', 1, true))
        T.eq(rules.default_context_link(idx, site_types), rules.link_value(SITE_CTX))
        T.denied(400, rules.default_context_link(idx, { "Weather" }))
        T.denied(400, rules.default_context_link(idx, nil))
        T.denied(400, rules.default_context_link(idx, {}))
    end)

    T.test("query body: the @context URLs; selectors are checked for form", function()
        local function facts(json)
            return rules.query_body_facts(T.json(json))
        end
        T.ok(facts('{"type":"Query","entities":[{"type":"ParkingSpot"},'
            .. '{"id":"' .. id1 .. '"},{"idPattern":"^urn:ngsi-ld:P.*"}]}'))
        T.ok(facts('{"attrs":["status"]}'))
        T.eq(facts('{"entities":[{"id":"x"}],"@context":"https://evil/c"}').contexts,
            { "https://evil/c" })
        T.denied(400, facts('{"entities":[{"type":"T","ngsi-ld:id":"x"}]}'))
        T.denied(400, facts('{"entities":[{"type":"T","idpattern":".*"}]}'))
        T.denied(400, facts('{"entities":[{"id":5}]}'))
        T.denied(400, facts('{"entities":[{"idPattern":5}]}'))
        T.denied(400, facts('{"entities":[]}'))
        T.denied(400, facts('{"csourceInfo":1}'))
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
