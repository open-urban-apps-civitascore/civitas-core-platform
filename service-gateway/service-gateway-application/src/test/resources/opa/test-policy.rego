# Test policy for the test module of the service gateway (spec 2649, AC-4, AC-17).
# The input contract: caller {id, claims}, module, route, operation, method, pathParameters,
# correlationId.
package civitas.gateway.test

import rego.v1

readable_items := ["A", "C"] if input.caller.id == "alice"

readable_items := [] if input.caller.id == "bob"

# Proves the input contract: only with the expected module, route and Operation.
readable_items := ["B"] if {
	input.caller.id == "dave"
	input.module == "test"
	input.route == "/v1/test/items"
	input.operation == "read"
	input.method == "GET"
	input.caller.claims.preferred_username == "dave"
}
