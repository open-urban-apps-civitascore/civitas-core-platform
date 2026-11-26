--
-- This work and the accompanying materials are made available under the terms of the European
-- Union Public License (EU-PL) 1.2 which is available at
-- https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
--
-- SPDX-License-Identifier: EUPL-1.2
--
-- This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to
-- all the individual contributors:
-- Copyright (c) 2026 Civitas Connect e. V. and others.
--

-- Unit test runner for rules.lua. Run inside the APISIX image (see README.md):
--   resty -I /plugin -I /usr/local/apisix/deps/share/lua/5.1 t/run.lua

package.path = "t/?.lua;" .. package.path

local cjson = require("cjson.safe").new()
cjson.decode_array_with_array_mt(true)
cjson.encode_escape_forward_slash(false)

local rules = require("apisix.plugins.ngsi-ld-guard.rules")
rules.array_mt = cjson.array_mt
rules.null = cjson.null

local jsonschema = require("jsonschema")

local T = { passed = 0, failed = 0, rules = rules, cjson = cjson }

function T.test(name, fn)
    local ok, err = pcall(fn)
    if ok then
        T.passed = T.passed + 1
        print("PASS  " .. name)
    else
        T.failed = T.failed + 1
        print("FAIL  " .. name .. "\n      " .. tostring(err))
    end
end

local function show(v)
    if type(v) == "table" then
        return cjson.encode(v) or tostring(v)
    end
    return tostring(v)
end
T.show = show

-- Structural equality of two values. Tables are equal when they have the same keys with equal
-- values; the key order does not count. (The JSON encoding of a Lua table has no stable key order,
-- so comparing encodings made tests flaky, G-12.)
local function deep_equal(a, b)
    if type(a) ~= "table" or type(b) ~= "table" then
        return a == b
    end
    for k, v in pairs(a) do
        if not deep_equal(v, b[k]) then
            return false
        end
    end
    for k in pairs(b) do
        if a[k] == nil then
            return false
        end
    end
    return true
end
T.deep_equal = deep_equal

function T.eq(actual, expected, msg)
    if type(expected) == "table" then
        if not deep_equal(actual, expected) then
            error((msg or "") .. " expected " .. show(expected) .. ", got " .. show(actual), 2)
        end
    elseif actual ~= expected then
        error((msg or "") .. " expected " .. show(expected) .. ", got " .. show(actual), 2)
    end
end

function T.ok(v, msg)
    if not v then
        error("expected a true value: " .. (msg or ""), 2)
    end
end

-- Expects a rule result `nil, status, reason` with the given status.
function T.denied(status, res, st, reason, msg)
    if res ~= nil and res ~= false then
        error((msg or "") .. " expected status " .. status .. ", but the rule allowed: "
            .. show(res), 2)
    end
    if st ~= status then
        error((msg or "") .. " expected status " .. status .. ", got " .. show(st) .. " ("
            .. show(reason) .. ")", 2)
    end
end

-- Same as T.denied, with a message first: T.denied_m(status, msg, rule(...)).
function T.denied_m(status, msg, res, st, reason)
    return T.denied(status, res, st, reason, msg)
end

function T.json(s)
    local v, err = cjson.decode(s)
    if v == nil then
        error("bad test JSON: " .. tostring(err), 2)
    end
    return v
end

-- The plugin uses core.schema.check, which wraps the same jsonschema library.
function T.validator(schema, value)
    local f = jsonschema.generate_validator(schema)
    return f(value)
end

-- core.schema.TYPE_METADATA of APISIX: check_schema gets it for the plugin metadata.
T.TYPE_METADATA = 2

T.DS = "3f6c2a1e-0000-4000-8000-000000000001"
-- Another Dataset: its @context folder is not a folder of this route.
T.OTHER = "9a8b7c6d-0000-4000-8000-000000000002"

-- C3 (design 11.11, D16): the internal base is the folder of the Dataset on the read listener of
-- the context backend, <read base>/<dataset ID>.
T.CTX_READ = "http://civitas-ngsild-contexts:8080"
T.CTX_BASE = T.CTX_READ .. "/" .. T.DS

-- The route configuration: the facts of the Dataset.
T.route_conf = {
    dataset_id = T.DS,
    context_public_base = "http://api.localhost:9080/v1/datasets/" .. T.DS,
    context_internal_base = T.CTX_BASE,
    entity_types = {
        {
            type = "ParkingSpot",
            context_url = T.CTX_BASE .. "/urn:ds:parking:1.0.0:ParkingSpot",
            attributes = { status = "Property", capacity = "Property",
                           refParkingSite = "Relationship", location = "GeoProperty",
                           name = "LanguageProperty" },
            value_schemas = {
                status = { type = "string", enum = { "free", "occupied" } },
                capacity = { type = "integer", minimum = 0 },
                refParkingSite = { type = "string" },
                location = { type = "object", required = { "type" } },
                name = { type = "object" },
            },
            required = { "status" },
        },
        {
            type = "ParkingSite",
            context_url = T.CTX_BASE .. "/urn:ds:site:1.0.0:ParkingSite",
            attributes = { capacity = "Property", address = "Property" },
            value_schemas = { capacity = { type = "integer" } },
            required = {},
        },
    },
    notification_allowlist = { "https://*.stadt-x.de/" },
}

-- The plugin metadata: the settings of the gateway, with the defaults of the schema.
T.settings = {
    broker_url = "http://civitas-scorpio:9090",
    opa_url = "http://civitas-opa:8181",
    opa_policy = "civitas/ngsild/decision",
    history_enabled = true,
    anonymous_max_lifetime_seconds = 3600,
    max_body_bytes = 1048576,
    max_batch_entities = 1000,
    max_response_bytes = 10485760,
    timeout_ms = 10000,
}

-- What the plugin works with: both together.
T.conf = {}
for _, part in ipairs({ T.settings, T.route_conf }) do
    for k, v in pairs(part) do
        T.conf[k] = v
    end
end
T.idx = rules.build_index(T.conf)

function T.id(local_part)
    return "urn:ngsi-ld:" .. local_part
end

local files = { "test_path_query", "test_context_keys", "test_entities", "test_responses",
                "test_targets", "test_subscriptions", "test_handlers", "test_config",
                "test_format_cases", "test_attribute_cases", "test_operation_cases" }
for _, f in ipairs(files) do
    print("== " .. f)
    require(f)(T)
end

print(string.format("\n%d passed, %d failed", T.passed, T.failed))
if T.failed > 0 then
    os.exit(1)
end
