--
-- SPDX-License-Identifier: EUPL-1.2
-- Copyright (c) 2026 Civitas Connect e. V. and others.
--

-- Response rules: paging links and the size cap of the answers the plugin reads itself.
return function(T)
    local rules = T.rules

    T.test("test helper: tables are compared by content, not by key order (G-12)", function()
        T.ok(T.deep_equal({ type = "Relationship", object = "x" }, { object = "x", type = "Relationship" }))
        T.ok(T.deep_equal({ a = { 1, 2 }, b = { c = true } }, { b = { c = true }, a = { 1, 2 } }))
        T.ok(not T.deep_equal({ 1, 2 }, { 2, 1 }), "array order counts")
        T.ok(not T.deep_equal({ a = 1 }, { a = 1, b = 2 }), "extra key")
        T.ok(not T.deep_equal({ a = 1, b = 2 }, { a = 1 }), "missing key")
        T.ok(not T.deep_equal({ a = "1" }, { a = 1 }), "type of a value")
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
end
