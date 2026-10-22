--
-- SPDX-License-Identifier: EUPL-1.2
-- Copyright (c) 2026 Civitas Connect e. V. and others.
--

-- Response rules: join filter (AC-41) and /types, /attributes (AC-39, AC-40).
return function(T)
    local rules, idx, DS, OTHER = T.rules, T.idx, T.DS, T.OTHER
    -- D10: OPA decides which IDs of a response are own (allowed_ids; Rego
    -- test_response_ids_of_dataset_only). OWN is that decision for the tests of the filter.
    local function OWN(id)
        return rules.has_dataset_prefix(id, DS)
    end
    local own_site = T.id("ParkingSite:1")
    local foreign = T.id("WeatherObserved:1", OTHER)

    T.test("join=flat: entities of another dataset are removed, own ones stay", function()
        local body = T.json('[{"id":"' .. T.id("ParkingSpot:42") .. '","type":"ParkingSpot"},'
            .. '{"id":"' .. own_site .. '","type":"ParkingSite"},'
            .. '{"id":"' .. foreign .. '","type":"WeatherObserved"}]')
        local out, changed = rules.filter_entities(body, OWN, false)
        T.ok(changed)
        T.eq(#out, 2)
        T.eq(out[2].id, own_site)
        local _, unchanged = rules.filter_entities(T.json('[{"id":"' .. own_site .. '"}]'), OWN)
        T.ok(not unchanged)
        out = rules.filter_entities(T.json('[{"id":"' .. foreign .. '"}]'), OWN)
        T.eq(T.cjson.encode(out), "[]")
    end)

    T.test("join=inline: foreign embedded entity keeps only the object ID (AC-41)", function()
        local body = T.json('{"id":"' .. T.id("ParkingSpot:42") .. '","type":"ParkingSpot",'
            .. '"refParkingSite":{"type":"Relationship","object":"' .. own_site .. '",'
            .. '"entity":{"id":"' .. own_site .. '","type":"ParkingSite","capacity":{"type":"Property","value":5}}},'
            .. '"refWeather":{"type":"Relationship","object":"' .. foreign .. '",'
            .. '"observedAt":"2026-10-15T10:00:00Z",'
            .. '"entity":{"id":"' .. foreign .. '","type":"WeatherObserved","temperature":{"type":"Property","value":5}}}}')
        local out, changed = rules.filter_entities(body, OWN, true)
        T.ok(changed)
        T.eq(out.refParkingSite.entity.id, own_site)
        T.eq(out.refWeather, { type = "Relationship", object = foreign,
                               observedAt = "2026-10-15T10:00:00Z" })
    end)

    T.test("join=inline: nested, list, object-embedded and keyValues forms", function()
        local body = T.json('[{"id":"' .. T.id("ParkingSpot:42") .. '","type":"ParkingSpot",'
            .. '"refSite":{"object":"' .. own_site .. '","entity":{"id":"' .. own_site
            .. '","type":"ParkingSite","refW":{"object":"' .. foreign .. '","entity":{"id":"'
            .. foreign .. '","type":"W"}}}},'
            .. '"refList":{"type":"ListRelationship","objectList":[],"entityList":[{"id":"'
            .. foreign .. '","type":"W"},{"id":"' .. own_site .. '","type":"ParkingSite"}]},'
            .. '"refObj":{"type":"Relationship","object":{"id":"' .. foreign .. '","type":"W"}},'
            .. '"refKv":{"id":"' .. foreign .. '","type":"W","temperature":3},'
            .. '"status":{"type":"Property","value":{"id":"urn:x:y","type":"NotAnEntity"}}}]')
        local out = rules.filter_entities(body, OWN, true)
        local e = out[1]
        T.eq(e.refSite.entity.refW, { type = "Relationship", object = foreign })
        T.eq(#e.refList.entityList, 1)
        T.eq(e.refList.entityList[1].id, own_site)
        T.eq(e.refObj.object, foreign)
        T.eq(e.refKv, foreign)
        T.eq(e.status.value.id, "urn:x:y", "values are user data and stay unchanged")
    end)

    T.test("geo+json: features of another dataset are removed (F-15)", function()
        local body = T.json('{"type":"FeatureCollection","features":['
            .. '{"id":"' .. T.id("ParkingSpot:42") .. '","type":"Feature","geometry":null,'
            .. '"properties":{"type":"ParkingSpot","refWeather":{"type":"Relationship","object":"'
            .. foreign .. '","entity":{"id":"' .. foreign .. '","type":"W"}}}},'
            .. '{"id":"' .. foreign .. '","type":"Feature","geometry":null,'
            .. '"properties":{"type":"WeatherObserved"}}]}')
        local out, changed = rules.filter_entities(body, OWN, false)
        T.ok(changed)
        T.eq(out.type, "FeatureCollection")
        T.eq(#out.features, 1)
        T.eq(out.features[1].id, T.id("ParkingSpot:42"))
        T.ok(out.features[1].properties.refWeather.entity, "flat keeps embedded objects")
        body = T.json('{"type":"FeatureCollection","features":[{"id":"' .. foreign
            .. '","type":"Feature"}]}')
        T.eq(T.cjson.encode(rules.filter_entities(body, OWN).features), "[]")
        local _, unchanged = rules.filter_entities(T.json('{"type":"FeatureCollection",'
            .. '"features":[{"id":"' .. own_site .. '","type":"Feature"}]}'), OWN)
        T.ok(not unchanged)
    end)

    T.test("test helper: tables are compared by content, not by key order (G-12)", function()
        T.ok(T.deep_equal({ type = "Relationship", object = "x" }, { object = "x", type = "Relationship" }))
        T.ok(T.deep_equal({ a = { 1, 2 }, b = { c = true } }, { b = { c = true }, a = { 1, 2 } }))
        T.ok(not T.deep_equal({ 1, 2 }, { 2, 1 }), "array order counts")
        T.ok(not T.deep_equal({ a = 1 }, { a = 1, b = 2 }), "extra key")
        T.ok(not T.deep_equal({ a = 1, b = 2 }, { a = 1 }), "missing key")
        T.ok(not T.deep_equal({ a = "1" }, { a = 1 }), "type of a value")
    end)

    T.test("geo+json: inline filter in feature properties", function()
        local feature = '{"id":"' .. T.id("ParkingSpot:42") .. '","type":"Feature",'
            .. '"properties":{"type":"ParkingSpot","refWeather":{"type":"Relationship","object":"'
            .. foreign .. '","entity":{"id":"' .. foreign .. '","type":"W"}}}}'
        local out = rules.filter_entities(T.json('{"type":"FeatureCollection","features":['
            .. feature .. ']}'), OWN, true)
        T.eq(out.features[1].properties.refWeather, { type = "Relationship", object = foreign })
        out = rules.filter_entities(T.json(feature), OWN, true)
        T.eq(out.properties.refWeather, { type = "Relationship", object = foreign })
    end)

    -- H-1: pick and omit with join. Scorpio removes `id` (and `type`) of linked entities, so the
    -- filter must not need them: without an own-prefix id everything embedded goes.
    local rels = idx.rels
    local spot = T.id("ParkingSpot:42")
    local SECRET = "W-PRIVATE-SECRET"
    local function no_secret(v, msg)
        local enc = T.cjson.encode(v)
        T.ok(enc and not enc:find(SECRET, 1, true), (msg or "") .. ": " .. tostring(enc))
    end

    T.test("H-1: omit=refDevice{id}, inline: embedded entity without id is replaced", function()
        local body = T.json('[{"id":"' .. spot .. '","type":"ParkingSpot",'
            .. '"refParkingSite":{"type":"Relationship","object":"' .. foreign .. '",'
            .. '"observedAt":"2026-10-15T10:00:00Z",'
            .. '"entity":{"type":"WeatherObserved","status":{"type":"Property","value":"'
            .. SECRET .. '"}}}}]')
        local out, changed = rules.filter_entities(body, OWN, true, true, rels)
        T.ok(changed)
        T.eq(out[1].refParkingSite, { type = "Relationship", object = foreign,
                                      observedAt = "2026-10-15T10:00:00Z" })
        no_secret(out)
        -- the embedded entity without id and type in place of the object: no usable object
        body = T.json('{"id":"' .. spot .. '","type":"ParkingSpot","status":"free",'
            .. '"refParkingSite":{"type":"Relationship","object":{"status":{"type":"Property",'
            .. '"value":"' .. SECRET .. '"}}}}')
        out = rules.filter_entities(body, OWN, true, true, rels)
        T.eq(out.refParkingSite, nil, "the attribute is removed")
        T.eq(out.status, "free")
        no_secret(out)
        -- an embedded object with a foreign id, but an own object reference
        body = T.json('{"id":"' .. spot .. '","refParkingSite":{"object":"' .. own_site
            .. '","entity":{"id":"' .. foreign .. '","status":"' .. SECRET .. '"}}}')
        out = rules.filter_entities(body, OWN, true, true, rels)
        T.eq(out.refParkingSite, { type = "Relationship", object = own_site })
    end)

    T.test("H-1: pick=id,refDevice{status,temperature}, inline: no id, no type", function()
        -- normalized/concise: the Relationship has only the embedded entity
        local body = T.json('[{"id":"' .. spot .. '","refParkingSite":{"entity":{'
            .. '"status":{"type":"Property","value":"' .. SECRET .. '"},'
            .. '"temperature":{"type":"Property","value":21}}}}]')
        local out = rules.filter_entities(body, OWN, true, true, rels)
        T.eq(out[1].refParkingSite, nil)
        T.eq(out[1].id, spot)
        no_secret(out)
        -- keyValues: the value of the Relationship is the embedded entity
        body = T.json('[{"id":"' .. spot .. '","refParkingSite":{"status":"' .. SECRET
            .. '","temperature":21}}]')
        out = rules.filter_entities(body, OWN, true, true, rels)
        T.eq(out[1].refParkingSite, nil)
        no_secret(out)
        -- keyValues with a foreign id but without type: the reference stays
        body = T.json('[{"id":"' .. spot .. '","type":"ParkingSpot","refParkingSite":{"id":"'
            .. foreign .. '","status":"' .. SECRET .. '"}}]')
        out = rules.filter_entities(body, OWN, true, true, rels)
        T.eq(out[1].refParkingSite, foreign)
        -- a list of embedded entities (keyValues, multi-object)
        body = T.json('[{"id":"' .. spot .. '","refParkingSite":[{"status":"' .. SECRET
            .. '"},"' .. own_site .. '"]}]')
        out = rules.filter_entities(body, OWN, true, true, rels)
        T.eq(out[1].refParkingSite, { own_site })
        no_secret(out)
    end)

    T.test("H-1: join=flat: a top-level element without own id is removed", function()
        local body = '[{"id":"' .. spot .. '","type":"ParkingSpot"},'
            .. '{"type":"WeatherObserved","status":{"type":"Property","value":"' .. SECRET
            .. '"}},{"id":null,"status":"' .. SECRET .. '"},"' .. SECRET .. '"]'
        local out, changed = rules.filter_entities(T.json(body), OWN, false, true, rels)
        T.ok(changed)
        T.eq(#out, 1)
        T.eq(out[1].id, spot)
        no_secret(out)
        local o = { own = OWN, joined = true, inline = false, rels = rels }
        local enc = rules.filter_response("entities", 200, "application/json", body, o,
            T.cjson)
        T.ok(enc and not enc:find(SECRET, 1, true), "filter_response")
    end)

    T.test("H-1: geo+json with join: a Feature with id null is removed", function()
        local body = '{"type":"FeatureCollection","features":['
            .. '{"id":"' .. spot .. '","type":"Feature","geometry":null,'
            .. '"properties":{"type":"ParkingSpot"}},'
            .. '{"id":null,"type":"Feature","geometry":null,'
            .. '"properties":{"status":{"type":"Property","value":"' .. SECRET .. '"}}},'
            .. '{"type":"Feature","properties":{"status":"' .. SECRET .. '"}}]}'
        for _, inline in ipairs({ true, false }) do
            local out = rules.filter_entities(T.json(body), OWN, inline, true, rels)
            T.eq(#out.features, 1)
            T.eq(out.features[1].id, spot)
            no_secret(out)
        end
        -- inline in the properties of an own Feature, embedded entity without id
        body = '{"type":"FeatureCollection","features":[{"id":"' .. spot .. '","type":"Feature",'
            .. '"properties":{"type":"ParkingSpot","refParkingSite":{"type":"Relationship",'
            .. '"object":"' .. foreign .. '","entity":{"status":"' .. SECRET .. '"}}}}]}'
        local out = rules.filter_entities(T.json(body), OWN, true, true, rels)
        T.eq(out.features[1].properties.refParkingSite,
            { type = "Relationship", object = foreign })
        -- a single Feature or entity that is not own cannot be sent (502)
        local o = { own = OWN, joined = true, inline = true, rels = rels }
        T.eq(rules.filter_response("entities", 200, "application/geo+json",
            '{"type":"Feature","id":null,"properties":{"status":"' .. SECRET .. '"}}', o,
            T.cjson), nil)
        T.eq(rules.filter_response("entities", 200, "application/json",
            '{"status":"' .. SECRET .. '"}', o, T.cjson), nil)
    end)

    T.test("H-1 allowed: own embedded entity with id stays, pick without join stays", function()
        local body = T.json('[{"id":"' .. spot .. '","type":"ParkingSpot",'
            .. '"refParkingSite":{"type":"Relationship","object":"' .. own_site .. '",'
            .. '"entity":{"id":"' .. own_site .. '","type":"ParkingSite",'
            .. '"capacity":{"type":"Property","value":5}}}}]')
        local out, changed = rules.filter_entities(body, OWN, true, true, rels)
        T.ok(not changed)
        T.eq(out[1].refParkingSite.entity.capacity.value, 5)
        -- keyValues: own embedded entity
        body = T.json('[{"id":"' .. spot .. '","type":"ParkingSpot","refParkingSite":{"id":"'
            .. own_site .. '","type":"ParkingSite","capacity":5}}]')
        out, changed = rules.filter_entities(body, OWN, true, true, rels)
        T.ok(not changed)
        T.eq(out[1].refParkingSite.capacity, 5)
        -- pick=status without join: the scoped query answers without id; the elements stay
        local plain = '[{"status":{"type":"Property","value":"free"}},{"status":"occupied"}]'
        local o = { own = OWN, joined = false, inline = false, rels = rels }
        T.eq(rules.filter_response("entities", 200, "application/json", plain, o, T.cjson),
            plain)
        T.eq(rules.filter_response("entities", 200, "application/json",
            '{"status":"free"}', o, T.cjson), '{"status":"free"}')
        -- without join a Relationship to another Dataset (reference only) stays as it is
        local rel = '[{"id":"' .. spot .. '","refParkingSite":{"type":"Relationship",'
            .. '"object":"' .. foreign .. '"}}]'
        T.eq(rules.filter_response("entities", 200, "application/json", rel, o, T.cjson), rel)
        -- a Property value that is a JSON object stays (declared Property, keyValues)
        body = T.json('[{"id":"' .. spot .. '","type":"ParkingSpot","name":{"de":"x"}}]')
        out, changed = rules.filter_entities(body, OWN, true, true, rels)
        T.ok(not changed)
        T.eq(out[1].name, { de = "x" })
    end)

    T.test("D10: response_ids has every ID that the filter checks", function()
        local body = '[{"id":"' .. spot .. '","refSite":{"object":"' .. own_site .. '",'
            .. '"entity":{"id":"' .. own_site .. '","refW":{"object":"' .. foreign
            .. '","entity":{"id":"' .. T.id("W:9", OTHER) .. '"}}}},'
            .. '"refList":{"type":"ListRelationship","objectList":["' .. T.id("L:1", OTHER) .. '",'
            .. '{"object":"' .. T.id("L:2") .. '"}],"entityList":[{"id":"' .. T.id("E:1", OTHER)
            .. '"}]},"refKv":{"id":"' .. T.id("K:1", OTHER) .. '","type":"W"}},'
            .. '{"id":"' .. foreign .. '"}]'
        local o = { joined = true, inline = true, rels = rels }
        local ids = rules.response_ids(200, "application/json", body, o, T.cjson)
        local set = {}
        for _, id in ipairs(ids) do
            set[id] = true
        end
        for _, id in ipairs({ spot, own_site, foreign, T.id("W:9", OTHER), T.id("L:1", OTHER),
                              T.id("L:2"), T.id("E:1", OTHER), T.id("K:1", OTHER) }) do
            T.ok(set[id], id)
        end
        -- GeoJSON features and error answers
        ids = rules.response_ids(200, "application/geo+json", '{"type":"FeatureCollection",'
            .. '"features":[{"id":"' .. foreign .. '","type":"Feature"}]}', o, T.cjson)
        T.eq(ids, { foreign })
        T.eq(#rules.response_ids(404, "text/plain", "x", o, T.cjson), 0)
        T.eq(rules.response_ids(200, "text/plain", "x", o, T.cjson), nil)
        T.eq(rules.response_ids(200, "application/json", "{", o, T.cjson), nil)
    end)

    T.test("D10: the filter follows the decision of OPA, not the prefix", function()
        local body = '[{"id":"' .. spot .. '"},{"id":"' .. foreign .. '"}]'
        -- a decision that allows only the foreign ID keeps only that one
        local o = { own = rules.own_predicate({ foreign }), joined = false, inline = false,
                    rels = rels }
        T.eq(T.json(rules.filter_response("entities", 200, "application/json", body, o, T.cjson)),
            T.json('[{"id":"' .. foreign .. '"}]'))
        -- an empty decision removes every entity
        o.own = rules.own_predicate(nil)
        T.eq(rules.filter_response("entities", 200, "application/json", body, o, T.cjson), "[]")
    end)

    T.test("H-4: broker Link rel=next/prev is removed, other links stay", function()
        local ctx = '<http://c/ctx.jsonld>; rel="http://www.w3.org/ns/json-ld#context"; '
            .. 'type="application/ld+json"'
        local nxt = '</ngsi-ld/v1/entities?idPattern=%5Eurn&offset=20>; rel="next"'
        local prv = '</ngsi-ld/v1/entities?offset=0>; rel=prev'
        T.eq(rules.strip_paging_links(nxt), nil)
        T.eq(rules.strip_paging_links(nxt .. ", " .. prv), nil)
        T.eq(rules.strip_paging_links(ctx .. ", " .. nxt), ctx)
        T.eq(rules.strip_paging_links({ nxt, ctx, prv }), { ctx })
        T.eq(rules.strip_paging_links({ nxt }), nil)
        T.eq(rules.strip_paging_links(ctx), ctx)
        T.eq(rules.strip_paging_links('</x>; rel="Next"'), nil, "case does not count")
    end)

    local counts = { ParkingSpot = 5, ParkingSite = 0 }

    T.test("types: only types with entities of the dataset (AC-39)", function()
        local l = rules.entity_type_list(idx, counts)
        T.eq(l.type, "EntityTypeList")
        T.eq(l.typeList, { "ParkingSpot" })
        local d = rules.entity_types_details(idx, counts)
        T.eq(#d, 1)
        T.eq(d[1].typeName, "ParkingSpot")
        T.eq(d[1].entityCount, 5)
        T.eq(d[1].attributeNames, { "capacity", "location", "name", "refParkingSite", "status" })
        T.eq(T.cjson.encode(rules.entity_types_details(idx, {})), "[]")
    end)

    T.test("types: type info with count, none for types without entities", function()
        local info = rules.entity_type_info(idx, counts, "ParkingSpot")
        T.eq(info.type, "EntityTypeInfo")
        T.eq(info.entityCount, 5)
        T.eq(#info.attributeDetails, 5)
        T.eq(info.attributeDetails[4].attributeTypes, { "Relationship" })
        T.eq(rules.entity_type_info(idx, counts, "ParkingSite"), nil)
        T.eq(rules.entity_type_info(idx, counts, "WeatherObserved"), nil)
    end)

    T.test("attributes: only attributes of types with entities, counts of the dataset (AC-40)",
        function()
        local l = rules.attribute_list(idx, counts)
        T.eq(l.type, "AttributeList")
        T.eq(l.attributeList, { "capacity", "location", "name", "refParkingSite", "status" })
        local all = { ParkingSpot = 5, ParkingSite = 2 }
        local ac = { ParkingSpot = { capacity = 4, status = 5 }, ParkingSite = { capacity = 2 } }
        local a = rules.attribute_info(idx, all, ac, "capacity")
        T.eq(a.attributeCount, 6)
        T.eq(a.typeNames, { "ParkingSpot", "ParkingSite" })
        T.eq(a.attributeTypes, { "Property" })
        T.eq(rules.attribute_info(idx, all, ac, "location"), nil)
        T.eq(rules.attribute_info(idx, all, ac, "temperature"), nil)
        local d = rules.attributes_details(idx, all, ac)
        T.eq(#d, 2)
        T.eq(d[1].attributeName, "capacity")
        T.eq(d[2].attributeName, "status")
    end)

    -- G-2: the response filter fails closed.
    local opts = { own = OWN, inline = true }
    local codec = T.cjson
    local own = T.id("ParkingSpot:1")
    local function rejected(msg, out, reason)
        T.eq(out, nil, msg)
        T.ok(type(reason) == "string" and reason ~= "", msg)
    end

    T.test("response filter: own entities pass, foreign ones are removed (G-2)", function()
        local body = '[{"id":"' .. own .. '","type":"ParkingSpot"}]'
        T.eq(rules.filter_response("entities", 200, "application/json", body, opts, codec), body)
        local out = rules.filter_response("entities", 200, "application/ld+json; charset=utf-8",
            '[{"id":"' .. own .. '"},{"id":"' .. foreign .. '"}]', opts, codec)
        T.eq(T.json(out), T.json('[{"id":"' .. own .. '"}]'))
        out = rules.filter_response("entities", 200, "application/geo+json",
            '{"type":"FeatureCollection","features":[{"id":"' .. foreign .. '"}]}', opts, codec)
        T.eq(T.json(out).features[1], nil)
        T.eq(rules.filter_response("entities", 204, nil, "", opts, codec), "")
        T.eq(rules.filter_response("entities", 200, nil, nil, opts, codec), "")
        T.eq(rules.filter_response("entities", 404, "text/plain", "not found", opts, codec),
            "not found", "error answers of the broker carry no entities")
    end)

    T.test("response filter: not JSON, not decodable or not encodable is rejected (G-2)",
        function()
        local body = '[{"id":"' .. foreign .. '"}]'
        rejected("", rules.filter_response("entities", 200, "text/plain", body, opts, codec))
        rejected("", rules.filter_response("entities", 200, nil, body, opts, codec))
        rejected("", rules.filter_response("entities", 200, "application/json",
            body .. "x", opts, codec))
        local deep = string.rep("[", 1100) .. string.rep("]", 1100)
        rejected("deeper than the decoder limit", rules.filter_response("entities", 200,
            "application/json", '[{"id":"' .. foreign .. '","v":' .. deep .. '}]', opts, codec))
        local no_encode = { decode = codec.decode, encode = function() return nil end }
        rejected("", rules.filter_response("entities", 200, "application/json", body, opts,
            no_encode))
        rejected("", rules.filter_response("other", 200, "application/json", body, opts, codec))
    end)

    T.test("response size: larger than max_response_bytes is rejected (fail closed)",
        function()
        local function reader_of(chunks)
            local i = 0
            return function()
                i = i + 1
                return chunks[i]
            end
        end
        T.eq(rules.read_limited("6", reader_of({ "abc", "def" }), 6), "abcdef")
        T.eq(rules.read_limited(nil, reader_of({ "abc", "def" }), 6), "abcdef", "chunked")
        T.eq(rules.read_limited(nil, nil, 6), "", "no body")
        local body, reason, too_large = rules.read_limited("7", reader_of({ "x" }), 6)
        T.eq(body, nil)
        T.ok(too_large and reason:find("larger", 1, true), "Content-Length above the cap")
        body, reason, too_large = rules.read_limited(nil, reader_of({ "abcd", "efg" }), 6)
        T.eq(body, nil)
        T.ok(too_large, "real size above the cap")
        body, reason, too_large = rules.read_limited("3", reader_of({ "abcd", "efg" }), 6)
        T.ok(body == nil and too_large, "a wrong Content-Length does not help")
        body, reason, too_large = rules.read_limited(nil, function() return nil, "closed" end, 6)
        T.ok(body == nil and reason == "closed" and not too_large, "read error is no size error")
    end)

    T.test("response filter: subscription marker is removed (G-2)", function()
        local sub = '{"id":"urn:ngsi-ld:Subscription:' .. DS .. ':o:1","notification":'
            .. '{"endpoint":{"uri":"https://a.stadt-x.de/","receiverInfo":'
            .. '[{"key":"X-Civitas-Paused-By-Platform","value":"true"}]}}}'
        local out = rules.filter_response("subscription", 200, "application/json", sub, opts,
            codec)
        T.ok(not out:find("Paused", 1, true))
        rejected("", rules.filter_response("subscription", 200, "text/html", sub, opts, codec))
    end)
end
