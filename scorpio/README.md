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
| Runtime base | `gcr.io/distroless/java21-debian13:nonroot`, pinned by digest: no shell, no package manager |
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
`civitas/scorpio:6.0.1-patch11`). After a change of this directory, give the image a new name there,
so that `docker compose` builds it again. Behind a proxy:
`docker compose build --build-arg MAVEN_OPTS="-Dhttps.proxyHost=... -Dhttps.proxyPort=..."`.

## Limits

- One replica, also during a deploy: with more, most changes get no history.
- History buffer: Scorpio confirms an entity change to Kafka when it is in the history buffer in
  memory. A check every 5 s writes the buffer once 1 s has passed without a change, or once 1000
  changes wait, so a change waits up to about 6 s; a Dataset with a steady stream of writes can keep
  changes there for minutes. Every stop of Scorpio loses them, also deletes, whose history then
  stays. The next update of an entity whose create was lost adds its history again; the lost
  changes stay lost.
- Throughput: the history of one Dataset is written by one write run at a time, step by step.
- Erasure: while the history switch is on, deleting an entity or an attribute deletes its history
  in the database (patch 0006). Kafka keeps the entity changes for the retention time of the topic.
- First start: Scorpio reads the entity changes only once Kafka has assigned it the topic, which can
  be after it reports ready. Changes before that get no history and send no notification.
- Restart: Scorpio stops slower than the stop timeout, so the new instance reads Kafka only after
  45 s. The changes of that time stay in Kafka; their notifications come late.

## Image test

`test/run.sh` starts the image with PostgreSQL (PostGIS), Kafka and WireMock, as the deployment runs
it (one replica, schema mode, history on, read-only root file system), and checks the patches
through the NGSI-LD API, also after a tenant schema is dropped while Scorpio runs and after a
restart; `test/checks.sh` has the checks. The pipeline runs it
(`test-scorpio-image`) against the image it has built; the image gets its release tags only after
the test. Locally, with any Docker (no buildx needed):

```bash
SCORPIO_IMAGE=scorpio:local scorpio/test/run.sh   # KEEP=true keeps the stack afterwards
```

The log of Scorpio goes to `scorpio/target/image-test-scorpio.log`.
