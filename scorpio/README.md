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

## Limits

- One replica: the history works with one replica of Scorpio only. Upstream shares the history
  work between replicas with a hash of each change, while all replicas read the entity changes
  through one Kafka consumer group; with two replicas, most changes get no history. The
  subscription sync of the replicas runs through the same consumer group.
- History buffer: Scorpio confirms an entity change to Kafka when it has put it into the history
  buffer in memory, and writes the buffer about one second later. A stop without shutdown loses
  the changes in the buffer.
- Erasure: deleting an entity or an attribute deletes its history in the database (patch 0006).
  The Kafka topic of the entity changes keeps the changes for its retention time, which the
  deployment sets.

## Image test

`test/run.sh` starts the image with PostgreSQL (PostGIS), Kafka and WireMock, as the deployment runs
it (one replica, schema mode, history on, read-only root file system), and checks the patches
through the NGSI-LD API; `test/checks.sh` has the checks. The pipeline runs it
(`test-scorpio-image`) against the image it has built; the image gets its release tags only after
the test. Locally, with any Docker (no buildx needed):

```bash
SCORPIO_IMAGE=scorpio:local scorpio/test/run.sh   # KEEP=true keeps the stack afterwards
```

The log of Scorpio goes to `scorpio/target/image-test-scorpio.log`. The test waits for two things
that the readiness of Scorpio does not cover:

- On its first start (no stored Kafka offsets), Scorpio reads the entity changes only from the
  moment it is assigned the topic, which can be after it reports ready. The changes before are not
  in the history and send no notification. The test starts when a write reaches the history.
- After a restart, Scorpio reads Kafka again only when the session of the stopped instance has ended
  (45 s): it stops slower than the stop timeout, so its consumer does not leave the group. The
  changes of that time stay in Kafka; their notifications come late.
