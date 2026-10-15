--
-- SPDX-License-Identifier: EUPL-1.2
-- Copyright (c) 2026 Civitas Connect e. V. and others.
--

-- Shared test vectors for allowlist entries and notification targets (G-14). The portal backend and
-- the portal frontend read the same file, so the three rule sets cannot drift apart unnoticed.
return function(T)
    local rules = T.rules

    local f = assert(io.open("t/target-cases.json", "rb"))
    local cases = T.json(f:read("*a"))
    f:close()

    -- An entry is valid when it parses and its host is not forbidden: only then can it allow a
    -- target. A '*' label counts as a normal label for the host check.
    local function entry_valid(e)
        local entry = rules.parse_allowlist_entry(e)
        if not entry then
            return false
        end
        return not rules.host_is_forbidden(entry.host)
    end

    T.test("target cases: allowlist entry validity (" .. #cases.entries .. " cases)", function()
        local wrong = {}
        for _, c in ipairs(cases.entries) do
            if entry_valid(c.entry) ~= c.valid then
                wrong[#wrong + 1] = c.entry .. " (expected " .. tostring(c.valid) .. ")"
            end
        end
        if #wrong > 0 then
            error(table.concat(wrong, ", "))
        end
    end)

    T.test("target cases: notification targets (" .. #cases.targets .. " cases)", function()
        local wrong = {}
        for _, c in ipairs(cases.targets) do
            local ok = rules.check_notification_target(c.target, c.entries) == true
            if ok ~= c.allowed then
                wrong[#wrong + 1] = c.target .. " (expected " .. tostring(c.allowed) .. ")"
            end
        end
        if #wrong > 0 then
            error(table.concat(wrong, ", "))
        end
    end)
end
