# The read right on the payload of a dataset, shared with the copy of these rules in the NGSI-LD
# config adapter (authz/rego/cases/payload-read-cases.json, loaded as data.payload_read_cases).
# The adapter deletes the subscriptions of an owner without this right, so both must agree.

package civitas.authz.payload_read_cases_test

import rego.v1

import data.civitas.authz
import data.test.helpers.mock_http

read_request(dataset_id) := {
	"request": {
		"method": "GET",
		"path": concat("/", ["/v1/datasets", dataset_id, "weather/ngsi-ld/v1/entities"]),
		"headers": {
			"x-userinfo": mock_http.encode_userinfo("user-1"),
			"host": "api.localhost",
		},
	},
	"service": {"name": "frost-server"},
	"route": {"labels": {"civitas-named-api-standard": "NGSI_LD"}},
}

# The user context and the pool of the case under test (data.payload_read_case).
mock_send(req) := {"status_code": 200, "body": data.payload_read_case.userContext} if {
	contains(req.url, "user-context")
}

mock_send(req) := {"status_code": 200, "body": {"poolId": data.payload_read_case.poolId}} if {
	contains(req.url, "dataset-pool")
}

test_payload_read_cases_are_loaded if {
	count(data.payload_read_cases) > 0
}

test_every_payload_read_case_matches if {
	every c in data.payload_read_cases {
		result := authz.decision with http.send as mock_send
			with data.config as mock_http.mock_config
			with data.backends.frost_server.api_host as "api.localhost"
			with data.payload_read_case as c
			with input as read_request(c.datasetId)
		result.allow == c.allowed
	}
}
