# Decision Log Masking Policy
#
# OPA's decision_logs.console dumps full input to stdout. Without masking,
# this includes raw JWTs and encoded user claims — tokens that MUST NOT
# appear in logs (TR-03187, OWASP Logging Cheat Sheet).
#
# This policy removes sensitive authentication headers from decision log
# entries before they are written. The mask paths use JSON Pointer notation
# into the decision log entry structure.
#
# See: https://www.openpolicyagent.org/docs/latest/management-decision-logs/#masking

package system.log

import rego.v1

# Raw JWT bearer token — never needed in logs
mask contains "/input/request/headers/X-Access-Token"
mask contains "/input/request/headers/x-access-token"

# Base64-encoded user claims (contains sub, email, name) — PII
mask contains "/input/request/headers/X-Userinfo"
mask contains "/input/request/headers/x-userinfo"

# Belt-and-suspenders: mask Authorization header if APISIX ever forwards it
mask contains "/input/request/headers/authorization"
mask contains "/input/request/headers/Authorization"

# NGSI-LD guard decisions (policy/ngsild.rego, C11): subscription IDs hold the user ID (`sub`) of
# their owner (spec epic-295, section 7). The facts of the subscription of the request and the
# subscription IDs of a broker page are masked.
mask contains "/input/ngsild/request/subscription"

mask contains "/input/ngsild/response/subscription_ids"

# The same owner part in the request path of every decision (the opa plugin of a route and the
# guard both send it) and in the reason of a guard decision. The visible subscriptions are removed.
mask contains {"op": "upsert", "path": "/input/request/path", "value": masked} if {
	masked := without_subscription_owner(input.input.request.path)
	masked != input.input.request.path
}

mask contains {"op": "upsert", "path": "/result/reason", "value": masked} if {
	masked := without_subscription_owner(input.result.reason)
	masked != input.result.reason
}

mask contains "/result/visible_subscriptions" if input.result.visible_subscriptions

# A text with the owner part of each subscription ID replaced by ***, also in the
# percent-encoded form of a path.
without_subscription_owner(s) := regex.replace(
	s,
	`(?i)(urn(:|%3A)ngsi-ld(:|%3A)Subscription(:|%3A))[^:/?#%]+`,
	"${1}***",
) if is_string(s)
