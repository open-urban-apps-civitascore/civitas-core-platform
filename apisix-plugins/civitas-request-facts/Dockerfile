# The civitas-request-facts plugin, packaged so that a deployment can install it without an APISIX
# image of its own. The image has no service: an init container of the APISIX pod runs `cp` from it
# once (busybox shell of the base image) to copy the Lua file into a volume, and APISIX loads it
# through extra_lua_path. See components/apisix in the civitas-core-deployment repository.
#
# Build context: this directory. Only the plugin code goes in (.dockerignore).

FROM alpine:3.24.4@sha256:f59abe656b692d901e184be3445e084786602108599d2a51d229c0f5a48c71bf

# The directory is created before the copy, because a path COPY --chmod creates inherits that mode
# and a directory without the execute bit cannot be entered.
RUN mkdir -p /opt/civitas/apisix-plugins/apisix/plugins

# World-readable: the pod that copies it runs as the operator's user, not as a user of this image.
COPY --chmod=444 apisix/plugins/civitas-request-facts.lua /opt/civitas/apisix-plugins/apisix/plugins/

USER 1000:1000
