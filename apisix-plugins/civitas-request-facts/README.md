# civitas-request-facts (APISIX plugin)

The APISIX `opa` plugin never sends the request body, but some permissions depend on an object the body names, for example the data pool a dataset moves to. This plugin copies a fixed list of body fields into the header `x-civitas-request-facts`, before `opa` runs. OPA decides on these values, and the portal backend executes only them.

The rules, the fields and the statuses are in the header comment of `apisix/plugins/civitas-request-facts.lua`. Which endpoint needs which field is decided in OPA (`authz/rego/policy/facts_rules.rego`).

## Tests

Unit tests run with `resty` in the APISIX image, with a stub of `apisix.core`:

```bash
docker run --rm -v "$PWD:/plugin:ro" -w /plugin --entrypoint /usr/local/openresty/bin/resty apache/apisix:3.17.0-debian -I /plugin -I /usr/local/apisix/deps/share/lua/5.1 t/run.lua
```

The CI job `test-civitas-request-facts` runs the same command.

## How it reaches an installation

| Where | How |
|---|---|
| Dev environment | `dev-environment/apisix` mounts the Lua file; the CI API test copies it into its APISIX image |
| Deployment | The pipeline publishes the image `civitas-request-facts` with the version of the repository. An init container of the APISIX pod copies the Lua file out of it (civitas-core-deployment, `components/apisix`) |

A new body field goes into `FIELDS` of the plugin, `RequestFactPointers` of the backend and a rule in OPA; see "To add a case" in `authz/rego/README.md`.
