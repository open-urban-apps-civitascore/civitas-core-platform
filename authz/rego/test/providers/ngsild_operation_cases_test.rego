# The NGSI-LD operations of a named API, shared with the tests of the ngsi-ld-guard plugin
# (apisix-plugins/ngsi-ld-guard/t/operation-cases.json, loaded as data.ngsi_ld_operation_cases).
# Each operation has a configured pattern, and each switch turns off exactly the operations that
# need it: a new write that the switch "Enable data writes" does not cover fails here.

package civitas.authz.providers.ngsild_operation_cases_test

import rego.v1

import data.civitas.authz.providers.frost_server

api_host := "api.example.test"

base := "/v1/datasets/dataset-42/weather/ngsi-ld/v1"

request(c, writes, subscriptions) := {
	"request": {
		"method": c.method,
		"path": concat("/", [base, c.rest]),
		"headers": {"host": api_host},
	},
	"route": {"labels": {
		"civitas-named-api-standard": "NGSI_LD",
		"civitas-ngsild-writes-enabled": writes,
		"civitas-ngsild-subscriptions-enabled": subscriptions,
	}},
}

# The pattern of an operation as a set: empty when the request gets none (the default "").
patterns(c, writes, subscriptions) := {p |
	p := frost_server.path_pattern with input as request(c, writes, subscriptions)
		with data.backends.frost_server.api_host as api_host
	p != ""
}

test_operation_cases_are_loaded if {
	count(data.ngsi_ld_operation_cases) > 0
}

test_every_operation_has_a_configured_pattern if {
	every c in data.ngsi_ld_operation_cases {
		some p in patterns(c, "true", "true")
		frost_server.endpoints[p]
	}
}

test_writes_switch_turns_off_exactly_the_writes if {
	every c in data.ngsi_ld_operation_cases {
		off := count(patterns(c, "false", "true")) == 0
		needs_switch := c.switch == "writes"
		off == needs_switch
	}
}

test_subscriptions_switch_turns_off_exactly_the_subscription_changes if {
	every c in data.ngsi_ld_operation_cases {
		off := count(patterns(c, "true", "false")) == 0
		needs_switch := c.switch == "subscriptions"
		off == needs_switch
	}
}

test_every_ngsi_ld_pattern_is_an_operation if {
	covered := {p | some c in data.ngsi_ld_operation_cases; some p in patterns(c, "true", "true")}
	every k in {k | some k, _ in frost_server.endpoints; startswith(k, "/v1/datasets/{id}/ngsi-ld/")} {
		k in covered
	}
}
