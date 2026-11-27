# The container of the checks (checks.sh) of the image test.
FROM alpine:3.24.4@sha256:f59abe656b692d901e184be3445e084786602108599d2a51d229c0f5a48c71bf
RUN apk add --no-cache bash curl jq postgresql-client
COPY checks.sh /checks.sh
ENTRYPOINT ["bash", "/checks.sh"]
