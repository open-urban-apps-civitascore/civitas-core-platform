--
-- SPDX-License-Identifier: EUPL-1.2
-- Copyright (c) 2026 Civitas Connect e. V. and others.
--

-- Shared test vectors for one attribute of a write (R-22, R-39, AC-6). The Pipeline sink reads
-- the same file (AttributeCasesTest), so the API and the Pipeline accept the same attributes.
return function(T)
    local rules = T.rules

    local f = assert(io.open("t/attribute-cases.json", "rb"))
    local cases = T.json(f:read("*a")).cases
    f:close()

    T.test("attribute cases: API and Pipeline accept the same attributes (" .. #cases
        .. " cases)", function()
        local wrong = {}
        for _, c in ipairs(cases) do
            local ix = rules.build_index({
                dataset_id = T.DS,
                context_internal_base = T.conf.context_internal_base,
                entity_types = { {
                    type = "ParkingSpot",
                    context_url = T.conf.entity_types[1].context_url,
                    attributes = { a = c.declared },
                    value_schemas = { a = c.schema },
                } },
            })
            local ok = rules.validate_entity({ id = T.id("ParkingSpot:1"), type = "ParkingSpot",
                a = c.attribute }, ix, { mode = "create", validator = T.validator })
            if (ok ~= nil) ~= c.valid then
                wrong[#wrong + 1] = c.note .. " (expected " .. tostring(c.valid) .. ")"
            end
        end
        if #wrong > 0 then
            error(table.concat(wrong, ", "))
        end
    end)
end
