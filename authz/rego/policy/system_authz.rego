# OPA API Authorization
#
# OPA runs with --authorization=basic, so it asks this policy before it serves any request to its
# own REST API. Only the gateway's decision query and the health check are allowed. Every write to
# policies or data, and every other read, is refused with 401, even for a caller that can reach
# the port (TR-03187 AR-1, AR-23, DH-3, W-20).
#
# Policies and data load only from the files in the image at startup.
#
# See: https://www.openpolicyagent.org/docs/security#authentication-and-authorization

package system.authz

import rego.v1

default allow := false

# Documents a caller may query with POST /v1/data/<path>.
decision_paths := {["civitas", "authz", "decision"]}

# The decision query of the APISIX opa plugin. Query parameters such as explain, instrument or
# metrics are refused: they return evaluation details the gateway does not need.
allow if {
	input.method == "POST"
	input.path[0] == "v1"
	input.path[1] == "data"
	array.slice(input.path, 2, count(input.path)) in decision_paths
	count(input.params) == 0
}

# The health probes. Their query parameters only select what the check covers.
allow if {
	input.method == "GET"
	input.path == ["health"]
}
