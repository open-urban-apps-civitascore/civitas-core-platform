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
`civitas/scorpio:6.0.1-patch8`). After a change of this directory, give the image a new name there,
so that `docker compose` builds it again. Behind a proxy:
`docker compose build --build-arg MAVEN_OPTS="-Dhttps.proxyHost=... -Dhttps.proxyPort=..."`.
