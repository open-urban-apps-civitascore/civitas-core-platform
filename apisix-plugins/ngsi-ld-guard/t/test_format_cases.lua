--
-- SPDX-License-Identifier: EUPL-1.2
-- Copyright (c) 2026 Civitas Connect e. V. and others.
--

-- Shared test vectors for the value formats date-time, date and time (H-5). The plugin rules are
-- the reference; the NiFi test reads the same file, so both sides give the same result.
return function(T)
    local rules = T.rules

    local f = assert(io.open("t/format-cases.json", "rb"))
    local cases = T.json(f:read("*a")).cases
    f:close()

    T.test("format cases: date-time, date, time (" .. #cases .. " cases)", function()
        T.ok(#cases > 0, "no cases")
        local wrong = {}
        for _, c in ipairs(cases) do
            local schema = { type = "string", format = c.format }
            local ok = rules.check_value(schema, c.value, T.validator) == true
            if ok ~= c.valid then
                wrong[#wrong + 1] = c.format .. " " .. c.value .. " (expected "
                    .. tostring(c.valid) .. ")"
            end
        end
        if #wrong > 0 then
            error(table.concat(wrong, ", "))
        end
    end)
end
