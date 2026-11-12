--
-- SPDX-License-Identifier: EUPL-1.2
-- Copyright (c) 2026 Civitas Connect e. V. and others.
--

-- The configuration contract of the plugin. The config adapter writes route-config.json into each
-- route (ApisixSagaHandlerTest compares its output with this file); the deployment writes
-- metadata.json as the plugin metadata. Both must pass the schemas of the plugin, which reject
-- unknown and missing keys, so a renamed key fails at the write instead of taking a default.
return function(T)
    local plugin = T.plugin
    if not plugin then
        T.test("config: the plugin is loaded", function()
            error("test_handlers did not load the plugin")
        end)
        return
    end

    local function read(path)
        local f = assert(io.open(path, "rb"))
        local value = T.json(f:read("*a"))
        f:close()
        return value
    end

    -- The validator adds the defaults to the value, so each check gets its own copy.
    local function copy(value)
        return T.json(T.cjson.encode(value))
    end

    local function valid(schema, value)
        return T.validator(schema, copy(value))
    end

    local route = read("t/route-config.json")
    local metadata = read("t/metadata.json")
    -- The keys without a default, named here and not read from the schema.
    local ROUTE_KEYS = { "dataset_id", "context_public_base", "context_internal_base",
                         "entity_types", "notification_allowlist" }
    local OPERATOR_KEYS = { "broker_url", "opa_url", "history_enabled",
                            "anonymous_max_lifetime_seconds" }

    T.test("config: the route configuration of the config adapter passes the plugin schema",
        function()
        local ok, err = valid(plugin.schema, route)
        T.ok(ok, err)
    end)

    T.test("config: the route schema rejects an unknown or a missing key", function()
        local c = copy(route)
        c.broker_url = "http://civitas-scorpio:9090"
        T.ok(not valid(plugin.schema, c), "a gateway setting in the route")
        for _, key in ipairs(ROUTE_KEYS) do
            c = copy(route)
            c[key] = nil
            T.ok(not valid(plugin.schema, c), "without " .. key)
        end
        c = copy(route)
        c.entity_types[1].colour = "red"
        T.ok(not valid(plugin.schema, c), "an unknown key of an entity type")
    end)

    T.test("config: the plugin metadata of the deployment passes the metadata schema", function()
        local ok, err = valid(plugin.metadata_schema, metadata)
        T.ok(ok, err)
        local stored = copy(metadata)
        stored.id = "ngsi-ld-guard"
        ok, err = valid(plugin.metadata_schema, stored)
        T.ok(ok, "APISIX stores the plugin name with the metadata: " .. tostring(err))
    end)

    T.test("config: the metadata schema rejects an unknown or a missing key; the values of the "
        .. "operator have no default", function()
        local m = copy(metadata)
        m.history_enable = false
        T.ok(not valid(plugin.metadata_schema, m), "a misspelled key")
        m = copy(metadata)
        m.dataset_id = T.DS
        T.ok(not valid(plugin.metadata_schema, m), "a fact of a Dataset")
        m = copy(metadata)
        m.core_context = T.rules.CORE_CONTEXT
        T.ok(not valid(plugin.metadata_schema, m), "the core context is fixed")
        for _, key in ipairs(OPERATOR_KEYS) do
            m = copy(metadata)
            m[key] = nil
            T.ok(not valid(plugin.metadata_schema, m), "without " .. key)
            T.eq(plugin.metadata_schema.properties[key].default, nil, key .. " has no default")
        end
        m = copy(metadata)
        m.anonymous_max_lifetime_seconds = 0
        T.ok(not valid(plugin.metadata_schema, m), "an anonymous subscription lives 1 s or more")
    end)

    T.test("config: APISIX checks the metadata with the metadata schema, which adds the defaults "
        .. "that the handler tests use", function()
        local m = copy(metadata)
        local ok, err = plugin.check_schema(m, T.TYPE_METADATA)
        T.ok(ok, err)
        for key, value in pairs(T.settings) do
            T.eq(m[key], value, key)
        end
        T.ok(not plugin.check_schema(copy(metadata)), "the route schema rejects the metadata")
        ok, err = plugin.check_schema(copy(route))
        T.ok(ok, err)
    end)
end
