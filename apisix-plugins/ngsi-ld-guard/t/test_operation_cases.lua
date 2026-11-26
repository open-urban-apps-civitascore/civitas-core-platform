--
-- SPDX-License-Identifier: EUPL-1.2
-- Copyright (c) 2026 Civitas Connect e. V. and others.
--

-- The NGSI-LD operations of a named API. The Rego tests read the same file
-- (authz/rego/test/providers/ngsild_operation_cases_test.rego): the plugin and the policy know the
-- same operations, and the switch of each one.
return function(T)
    local f = assert(io.open("t/operation-cases.json", "rb"))
    local cases = T.json(f:read("*a")).ngsi_ld_operation_cases
    f:close()

    T.test("operation cases: the plugin knows every operation (" .. #cases .. " cases)",
        function()
        local wrong = {}
        for _, c in ipairs(cases) do
            local segs = {}
            for s in c.rest:gmatch("[^/]+") do
                segs[#segs + 1] = s
            end
            local route, st = T.rules.classify(c.method, segs)
            if not route or route.kind ~= c.kind then
                wrong[#wrong + 1] = c.method .. " " .. c.rest .. " -> "
                    .. tostring(route and route.kind or st)
            end
        end
        if #wrong > 0 then
            error(table.concat(wrong, ", "))
        end
    end)
end
