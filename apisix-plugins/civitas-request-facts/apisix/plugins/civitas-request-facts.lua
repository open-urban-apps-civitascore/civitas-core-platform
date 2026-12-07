-- Copies allow-listed fields of a JSON request body into one header that OPA reads:
--
--   x-civitas-request-facts: base64url({"v":1, "status":"ok", "facts":{"/datapoolId":"<uuid>"}})
--
-- The opa plugin never sends the body, so OPA cannot see which object a body names (for example
-- the target data pool of a dataset move). The built-in proxy-rewrite with $post_arg is not enough:
-- it renders null as "userdata: NULL", cannot carry lists, and a route-level proxy-rewrite replaces
-- the plugin-config one. Remove this plugin once the opa plugin forwards the body.
--
-- Rules:
--   * Only the JSON pointers in FIELDS are read: every pointer the portal-backend checks
--     (RequestFactPointers), so a plugin config is just {}. Values must be a string, null or a list
--     of strings (identifiers only, never content or credentials). A "*" token walks a list: the
--     fact is the list of the distinct non-null values the rest of the pointer finds in its items.
--   * The header is set on every request, so a client-sent copy never reaches OPA or the upstream.
--     The name is lower case on purpose: a mixed-case name lets a client copy survive.
--   * status is "ok" or the reason the facts are unusable; OPA denies every rule that needs facts
--     unless status is "ok". Which endpoint needs which field is decided in OPA, not here.
--   * The backend parses the body itself. Where its reading differs from this one (a duplicate key,
--     another letter case), the value it executes differs from the fact, and it answers 403.
--   * Runs in the access phase before opa (priority 2050 > 2001). The body reaches the upstream
--     unchanged.
local core = require("apisix.core")
local ngx = ngx
local type, ipairs, pcall, getmetatable, setmetatable = type, ipairs, pcall, getmetatable, setmetatable

local plugin_name = "civitas-request-facts"
local HEADER = "x-civitas-request-facts"
local WRITE_METHODS = { POST = true, PUT = true, PATCH = true }
local FIELDS = {
    "/datapoolId",
    "/datapoolScope/datapoolIds",
    "/dataStructureVersionId",
    "/connector/apiCalls/*/dataStructureVersionId",
}

local schema = {
    type = "object",
    properties = {
        max_body_size = { type = "integer", minimum = 1, default = 1048576 },
        max_header_size = { type = "integer", minimum = 64, default = 4096 },
    },
}

local _M = { version = 0.1, priority = 2050, name = plugin_name, schema = schema }

function _M.check_schema(conf)
    return core.schema.check(schema, conf)
end

local function is_array(v)
    return type(v) == "table" and getmetatable(v) == core.json.array_mt
end

local function is_object(v)
    return type(v) == "table" and not is_array(v)
end

local function tokens_of(pointer)
    local tokens = {}
    for token in pointer:gmatch("/([^/]*)") do
        tokens[#tokens + 1] = token
    end
    return tokens
end

-- Returns value, true when the pointer exists (value may be JSON null); nil otherwise. A "*"
-- exists where the list does and yields the distinct non-null values found in its items.
local function lookup(cur, tokens, from)
    for i = from, #tokens do
        local token = tokens[i]
        if token == "*" then
            if not is_array(cur) then
                return nil
            end
            local values, seen = setmetatable({}, core.json.array_mt), {}
            for _, item in ipairs(cur) do
                local value, found = lookup(item, tokens, i + 1)
                if found and value ~= core.json.null and not seen[value] then
                    seen[value] = true
                    values[#values + 1] = value
                end
            end
            return values, true
        end
        if not is_object(cur) then
            return nil
        end
        cur = cur[token]
        if cur == nil then
            return nil
        end
    end
    return cur, true
end

-- Facts are identifiers only: a string, null, or a list of strings.
local function acceptable(v)
    if v == core.json.null or type(v) == "string" then
        return true
    end
    if not is_array(v) then
        return false
    end
    for _, item in ipairs(v) do
        if type(item) ~= "string" then
            return false
        end
    end
    return true
end

local function read_facts(conf, ctx)
    if not WRITE_METHODS[core.request.get_method()] then
        return "no_body"
    end
    local ct = (core.request.header(ctx, "Content-Type") or ""):lower()
    -- A write without a body and without a type (e.g. POST .../release) is not an unusable body.
    -- With a type the body is read below: HTTP/2 may omit Content-Length.
    local length = core.request.header(ctx, "Content-Length")
    if ct == "" and (length == nil or length == "0")
            and not core.request.header(ctx, "Transfer-Encoding") then
        return "no_body"
    end
    if core.request.header(ctx, "Content-Encoding") then
        return "encoded"
    end
    if not (ct:find("application/json", 1, true) or ct:find("+json", 1, true)) then
        return "unsupported_type"
    end
    local body, err = core.request.get_body(conf.max_body_size, ctx)
    if err then
        -- get_body reports an exceeded limit with this text; any other error is a failed read.
        if err:find("greater than the maximum size", 1, true) then
            return "too_large"
        end
        core.log.warn("cannot read the request body: ", err)
        return "read_error"
    end
    if not body or body == "" then
        return "no_body"
    end
    local ok, doc = pcall(core.json.decode, body)
    if not ok or doc == nil then
        return "not_json"
    end
    if not is_object(doc) then
        return "not_object"
    end
    local facts = {}
    for _, pointer in ipairs(FIELDS) do
        local value, found = lookup(doc, tokens_of(pointer), 1)
        if found then
            if not acceptable(value) then
                return "invalid_value"
            end
            facts[pointer] = value
        end
    end
    return "ok", facts
end

local function base64url(s)
    return (ngx.encode_base64(s, true):gsub("%+", "-"):gsub("/", "_"))
end

function _M.access(conf, ctx)
    local status, facts = read_facts(conf, ctx)
    local value = base64url(core.json.encode({ v = 1, status = status, facts = facts or {} }))
    if #value > conf.max_header_size then
        core.log.warn("request facts of ", #value, " characters exceed max_header_size ",
                conf.max_header_size, " on ", core.request.get_method(), " ", ctx.var.uri,
                ", status too_many")
        value = base64url(core.json.encode({ v = 1, status = "too_many", facts = {} }))
    end
    core.request.set_header(ctx, HEADER, value)
end

return _M
