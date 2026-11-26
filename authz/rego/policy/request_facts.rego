# CIVITAS CORE AuthZ Policy - Request Facts
#
# The APISIX opa plugin never sends the request body. The gateway plugin civitas-request-facts
# copies allow-listed JSON pointers of the body into one header, which this module decodes:
#
#   x-civitas-request-facts: base64url({"v": 1, "status": "ok", "facts": {"/datapoolId": "<uuid>"}})
#
# The gateway rewrites the header on every request, so a client-sent copy never arrives here. A
# fact value is a string, null or a list of strings; an absent key means the body did not contain
# the field. Any other status (not_json, too_large, ...) or a missing or undecodable header makes
# `ok` false, so every rule that needs facts denies.
#
# This is the only place that reads the header. Which endpoint needs which fact lives in
# facts_rules.rego.

package civitas.authz.request_facts

import rego.v1

header_name := "x-civitas-request-facts"

# Undefined when the header is missing, not base64url or not JSON: decoding errors make the
# built-in call undefined instead of failing the evaluation.
document := json.unmarshal(base64url.decode(input.request.headers[header_name]))

default ok := false

ok if {
	document.v == 1
	document.status == "ok"
	is_object(document.facts)
}

facts := document.facts if ok

# has(pointer) is true when the body contained the field, also with the value null.
has(pointer) if {
	ok
	pointer in object.keys(facts)
}

# value(pointer) is the fact value; null stays null. Undefined when the body lacked the field.
value(pointer) := facts[pointer] if has(pointer)

# value_or_null(pointer) treats an absent field like an explicit null.
value_or_null(pointer) := object.get(facts, pointer, null)

# Only a canonical UUID counts as an object id; anything else falls to the strictest rule.
is_uuid(v) if {
	is_string(v)
	regex.match(`^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$`, v)
}
