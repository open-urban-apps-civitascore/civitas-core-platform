# The container of the checks (checks.sh) of the image test.
FROM alpine:3.24.3@sha256:be2656061b536c1883c4034790e21d0a09c5aaaf51968b89368a3c0371ea2c9a
RUN apk add --no-cache bash curl jq postgresql-client
COPY checks.sh /checks.sh
ENTRYPOINT ["bash", "/checks.sh"]
