# scorpio (image)

The container image of the NGSI-LD broker of the platform: the all-in-one runner of
[Scorpio](https://github.com/ScorpioBroker/ScorpioBroker) with Kafka (BSD-3-Clause), built from
the pinned source of release 6.0.1. Spec: epic-295 lean variant, Q22.

The deployment (civitas-core-deployment, component `scorpio`) runs this image. The pipeline
builds it for `linux/amd64` and `linux/arm64`, scans it and publishes it with the version of the
repository, like the other platform images.

| Item | Value |
|---|---|
| Source | `ScorpioBroker/ScorpioBroker`, commit `59675831` (6.0.1), checked with SHA-256, plus the patches in `patches/` |
| Runtime base | `gcr.io/distroless/java21-debian12:nonroot`, pinned by digest: no shell, no package manager |
| User | `nonroot` (65532). The application files belong to root and are read-only |
| Writable path | `/tmp` only (the deployment mounts an emptyDir and a read-only root file system) |
| Port | 9090 (NGSI-LD API and `/q/health/{started,live,ready}`) |
| Configuration | Environment variables only (`DBHOST`, `DBPORT`, `DBNAME`, `DBUSER`, `DBPASS`, `BUSHOST`, `BUSPORT`, ...). No credential is in the image |
| Tenant isolation | `SCORPIO_TENANT_ISOLATION`: `database` (default, one database for each tenant) or `schema` (one schema for each tenant in `DBNAME`). Patch 0002, see `patches/README.md` |

To update Scorpio: change `SCORPIO_COMMIT` and `SCORPIO_SHA256` in the `Dockerfile` (the
SHA-256 of `https://github.com/ScorpioBroker/ScorpioBroker/archive/<commit>.tar.gz`) and
`SCORPIO_VERSION`.

Build locally:

```bash
docker buildx build --platform linux/amd64 -t scorpio:local scorpio
```

The build applies the patches in `patches/` and runs their tests (see `patches/README.md`).

The dev environment builds the same image (`dev-environment/ngsi-ld/docker-compose.yml`, image
`civitas/scorpio:6.0.1-patch9`). After a change of this directory, give the image a new name there,
so that `docker compose` builds it again. Behind a proxy:
`docker compose build --build-arg MAVEN_OPTS="-Dhttps.proxyHost=... -Dhttps.proxyPort=..."`.

## Image test

`test/run.sh` starts the image with PostgreSQL (PostGIS), Kafka and WireMock, as the deployment runs
it (schema mode, history on, read-only root file system), and checks it through the NGSI-LD API:

| Area | Check |
|---|---|
| Datasets apart | The same entity ID in two tenants keeps its own value and history; a delete in one leaves the other; a join (`inline`, `flat`) returns only entities of the tenant of the request, also when the other tenant has the same ID |
| Subscriptions | A subscription with a public `jsonldContext` notifies with that URL in the `Link` header, also after a restart of Scorpio |
| Paging | 1000 entities of one batch write, read in pages of 100, return each entity once |
| History | Two updates within 2 s after the create are in the history, 20 of 20 tries; after an entity delete (alone, right after the create, in a batch) the Temporal API answers 404; a failed write of one entity keeps the updates of the others; after an attribute delete or a merge patch to `urn:ngsi-ld:null` the attribute has no value in the history |

The pipeline runs it (`test-scorpio-image`) against the image it has built; the image gets its
release tags only after the test. Locally, with any Docker (no buildx needed):

```bash
SCORPIO_IMAGE=scorpio:local scorpio/test/run.sh   # KEEP=true keeps the stack afterwards
```

The log of Scorpio goes to `scorpio/target/image-test-scorpio.log`. The test waits for two things
that the readiness of Scorpio does not cover:

- On its first start (no stored Kafka offsets), Scorpio reads the entity changes only from the
  moment it is assigned the topic, which can be after it reports ready. The changes before are not
  in the history and send no notification. The test starts when a write reaches the history.
- After a restart, Scorpio reads Kafka again only when the session of the stopped instance has ended
  (45 s): it stops slower than the stop timeout, so its consumer does not leave the group. Nothing is
  lost; the notifications come late.
