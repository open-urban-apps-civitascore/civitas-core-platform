-- Unit tests of civitas-request-facts. Run inside the APISIX image (see README.md):
--   resty -I /plugin -I /usr/local/apisix/deps/share/lua/5.1 t/run.lua
--
-- apisix.core needs a running request, so a stub stands in for it. Its json part is the cjson of
-- APISIX with the same settings: arrays decode with the array metatable.

local cjson = require("cjson.safe").new()
cjson.decode_array_with_array_mt(true)
cjson.encode_escape_forward_slash(false)
local b64 = require("ngx.base64")

local HEADER = "x-civitas-request-facts"
local LIMIT_ERROR = "request size 20 is greater than the maximum size 10 allowed"

-- The request the stub serves; each test sets it through run().
local req

package.loaded["apisix.core"] = {
    json = {
        decode = function(s)
            local v, err = cjson.decode(s)
            if err then
                error(err)
            end
            return v
        end,
        encode = cjson.encode,
        null = cjson.null,
        array_mt = cjson.array_mt,
    },
    request = {
        get_method = function()
            return req.method
        end,
        header = function(_, name)
            return req.headers[name]
        end,
        get_body = function(max_size)
            if req.body_error then
                return nil, req.body_error
            end
            if req.body and #req.body > max_size then
                return nil, LIMIT_ERROR
            end
            return req.body
        end,
        set_header = function(_, name, value)
            req.set[name] = value
        end,
    },
    log = {
        warn = function(...)
            req.warnings[#req.warnings + 1] = table.concat({ ... })
        end,
    },
    schema = {
        check = function()
            return true
        end,
    },
}

local plugin = require("apisix.plugins.civitas-request-facts")

local function run(method, headers, body, conf, body_error)
    req = { method = method, headers = headers or {}, body = body, body_error = body_error,
            set = {}, warnings = {} }
    plugin.access(conf or { max_body_size = 1048576, max_header_size = 4096 },
            { var = { uri = "/v1/datasources" } })
    local header = req.set[HEADER]
    assert(header, "header not set")
    local document = cjson.decode(b64.decode_base64url(header))
    return document, req.warnings, header
end

local function json(method, body, conf)
    return run(method, { ["Content-Type"] = "application/json" }, body, conf)
end

local passed, failed = 0, 0

local function test(name, fn)
    local ok, err = pcall(fn)
    if ok then
        passed = passed + 1
        print("PASS  " .. name)
    else
        failed = failed + 1
        print("FAIL  " .. name .. "\n      " .. tostring(err))
    end
end

local function eq(actual, expected, what)
    if actual ~= expected then
        error((what or "") .. ": expected " .. tostring(expected) .. ", got " .. tostring(actual), 2)
    end
end

local function list(v, expected, what)
    eq(getmetatable(v), cjson.array_mt, what .. " is a list")
    eq(#v, #expected, what .. " length")
    for i, item in ipairs(expected) do
        eq(v[i], item, what .. "[" .. i .. "]")
    end
end

-- Statuses

test("a read has no body", function()
    eq(run("GET").status, "no_body")
end)

test("a write without type and length has no body", function()
    eq(run("POST", {}, nil).status, "no_body")
end)

test("an encoded body is not read", function()
    eq(run("POST", { ["Content-Type"] = "application/json", ["Content-Encoding"] = "gzip" }, "x").status,
            "encoded")
end)

test("a body that is not JSON by type is unsupported", function()
    eq(run("POST", { ["Content-Type"] = "text/plain" }, "{}").status, "unsupported_type")
end)

test("a +json type is read", function()
    eq(run("PATCH", { ["Content-Type"] = "application/merge-patch+json" }, "{}").status, "ok")
end)

test("a body above the limit is too large", function()
    eq(json("POST", '{"datapoolId":"a"}', { max_body_size = 10, max_header_size = 4096 }).status,
            "too_large")
end)

test("a failed read is a read error, with a warning", function()
    local document, warnings = run("POST", { ["Content-Type"] = "application/json" }, nil, nil,
            "failed to open the body file")
    eq(document.status, "read_error")
    eq(#warnings, 1, "warnings")
    assert(warnings[1]:find("failed to open the body file", 1, true), warnings[1])
end)

test("a body that does not parse is not JSON", function()
    eq(json("POST", "{").status, "not_json")
end)

test("a list body is not an object", function()
    eq(json("POST", "[]").status, "not_object")
end)

test("a number is not an identifier", function()
    eq(json("POST", '{"datapoolId":1}').status, "invalid_value")
end)

-- Values

test("a string, null and an absent field", function()
    local facts = json("POST", '{"datapoolId":"a","dataStructureVersionId":null}').facts
    eq(facts["/datapoolId"], "a")
    eq(facts["/dataStructureVersionId"], cjson.null)
    eq(facts["/datapoolScope/datapoolIds"], nil, "absent field")
end)

test("a nested list of strings", function()
    local facts = json("PUT", '{"datapoolScope":{"datapoolIds":["a","b"]}}').facts
    list(facts["/datapoolScope/datapoolIds"], { "a", "b" }, "pool ids")
end)

test("a list with a number is invalid", function()
    eq(json("PUT", '{"datapoolScope":{"datapoolIds":["a",1]}}').status, "invalid_value")
end)

test("fields outside the list are not copied", function()
    local facts = json("POST", '{"name":"secret","datapoolId":"a"}').facts
    eq(facts["/name"], nil)
end)

-- "*" over the API calls

local API_CALLS = "/connector/apiCalls/*/dataStructureVersionId"

test("the versions of the API calls, without the ones that have none", function()
    local facts = json("PUT", '{"connector":{"apiCalls":[{"dataStructureVersionId":"v1"},'
            .. '{"name":"x"},{"dataStructureVersionId":null},{"dataStructureVersionId":"v2"}]}}').facts
    list(facts[API_CALLS], { "v1", "v2" }, "versions")
end)

test("a version that several API calls share appears once", function()
    local facts = json("PUT", '{"connector":{"apiCalls":[{"dataStructureVersionId":"v1"},'
            .. '{"dataStructureVersionId":"v1"}]}}').facts
    list(facts[API_CALLS], { "v1" }, "versions")
end)

test("API calls without versions give an empty list", function()
    local document, _, header = json("PUT", '{"connector":{"apiCalls":[{"name":"x"}]}}')
    list(document.facts[API_CALLS], {}, "versions")
    assert(b64.decode_base64url(header):find('"' .. API_CALLS .. '":[]', 1, true), "encodes []")
end)

test("no API calls in the body leaves the fact out", function()
    eq(json("PATCH", '{"connector":{"baseUrl":"https://x"}}').facts[API_CALLS], nil)
    eq(json("PATCH", '{"name":"x"}').facts[API_CALLS], nil)
end)

test("API calls that are not a list leave the fact out", function()
    eq(json("PUT", '{"connector":{"apiCalls":{"dataStructureVersionId":"v1"}}}').facts[API_CALLS], nil)
end)

test("a version of an API call that is not a string is invalid", function()
    eq(json("PUT", '{"connector":{"apiCalls":[{"dataStructureVersionId":7}]}}').status, "invalid_value")
end)

-- Header

test("the header replaces a client copy", function()
    local document = run("POST", { ["Content-Type"] = "application/json", [HEADER] = "forged" },
            '{"datapoolId":"a"}')
    eq(document.status, "ok")
    eq(document.v, 1)
end)

test("too many facts fall back to too_many, with a warning", function()
    local document, warnings = json("PUT", '{"datapoolScope":{"datapoolIds":["'
            .. string.rep("a", 200) .. '"]}}', { max_body_size = 1048576, max_header_size = 64 })
    eq(document.status, "too_many")
    eq(next(document.facts), nil, "no facts")
    eq(#warnings, 1, "warnings")
    assert(warnings[1]:find("/v1/datasources", 1, true), warnings[1])
end)

print(string.format("\n%d passed, %d failed", passed, failed))
if failed > 0 then
    os.exit(1)
end
