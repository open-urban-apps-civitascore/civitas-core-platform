# Stub of the OPA decision for the edge test. Not the policy of the platform: it decides only by
# path and by the caller that APISIX gives, so that the test sees what APISIX does with a decision.
#   /v1/edge/open/*    allowed for every caller and for anonymous; scope header for a caller only
#   /v1/edge/closed/*  allowed only with a caller; 401 without
package civitas.authz

import rego.v1

caller if input.request.headers["x-userinfo"]

scope_headers := {"X-Allowed-Scope-Ids": "11111111-1111-1111-1111-111111111111", "X-Allowed-Pool-Ids": "22222222-2222-2222-2222-222222222222"}

default decision := {"allow": false, "status_code": 403, "reason": "denied"}

decision := {"allow": true, "headers": scope_headers} if {
	startswith(input.request.path, "/v1/edge/")
	caller
}

decision := {"allow": true} if {
	startswith(input.request.path, "/v1/edge/open/")
	not caller
}

decision := {"allow": false, "status_code": 401, "reason": "no caller"} if {
	startswith(input.request.path, "/v1/edge/closed/")
	not caller
}
