#!/usr/bin/env bash
# Creates or updates one confidential OIDC client in the dev Keycloak realm, with a "groups"
# claim mapper. Optionally ensures a group and adds the default dev user to it. The Trino and the
# Superset dev stacks each run it for their own client.
set -euo pipefail

require_env() {
  local name="$1"
  if [ -z "${!name:-}" ]; then
    echo "Missing required environment variable: $name" >&2
    exit 1
  fi
}

extract_first_id() {
  grep -o '"id" : "[^"]*"' | head -n 1 | cut -d '"' -f 4 || true
}

wait_for_keycloak() {
  local max_attempts=60
  local attempt=1

  while [ "$attempt" -le "$max_attempts" ]; do
    if /opt/keycloak/bin/kcadm.sh config credentials \
      --server "$KEYCLOAK_INTERNAL_URL" \
      --realm master \
      --user "$KEYCLOAK_ADMIN_USERNAME" \
      --password "$KEYCLOAK_ADMIN_PASSWORD" >/dev/null 2>&1; then
      return 0
    fi

    sleep 2
    attempt=$((attempt + 1))
  done

  echo "Keycloak did not become ready in time" >&2
  exit 1
}

get_group_id() {
  /opt/keycloak/bin/kcadm.sh get groups -r "$KEYCLOAK_REALM" -q search="$1" | extract_first_id
}

ensure_group() {
  local group_name="$1"
  local group_id

  group_id="$(get_group_id "$group_name")"
  if [ -z "$group_id" ]; then
    /opt/keycloak/bin/kcadm.sh create groups -r "$KEYCLOAK_REALM" -s "name=$group_name" >/dev/null
    group_id="$(get_group_id "$group_name")"
  fi

  echo "$group_id"
}

get_client_id() {
  /opt/keycloak/bin/kcadm.sh get clients -r "$KEYCLOAK_REALM" -q clientId="$1" | extract_first_id
}

get_client_mapper_id() {
  /opt/keycloak/bin/kcadm.sh get "clients/$1/protocol-mappers/models" -r "$KEYCLOAK_REALM" | grep -B 1 '"name" : "groups"' | extract_first_id || true
}

write_client_file() {
  cat > /tmp/civitas-client.json <<EOF
{
  "clientId": "${KEYCLOAK_CLIENT_ID}",
  "name": "${KEYCLOAK_CLIENT_NAME}",
  "protocol": "openid-connect",
  "enabled": true,
  "clientAuthenticatorType": "client-secret",
  "secret": "${KEYCLOAK_CLIENT_SECRET}",
  "publicClient": false,
  "standardFlowEnabled": true,
  "implicitFlowEnabled": false,
  "directAccessGrantsEnabled": false,
  "serviceAccountsEnabled": false,
  "rootUrl": "${CLIENT_PUBLIC_URL}",
  "baseUrl": "${CLIENT_PUBLIC_URL}",
  "redirectUris": [
    "${CLIENT_PUBLIC_URL}${CLIENT_REDIRECT_PATH}"
  ],
  "webOrigins": [
    "${CLIENT_PUBLIC_URL}"
  ],
  "attributes": {
    "post.logout.redirect.uris": "${CLIENT_PUBLIC_URL}/*"
  }
}
EOF
}

write_groups_mapper_file() {
  cat > /tmp/civitas-groups-mapper.json <<'EOF'
{
  "name": "groups",
  "protocol": "openid-connect",
  "protocolMapper": "oidc-group-membership-mapper",
  "consentRequired": false,
  "config": {
    "full.path": "false",
    "id.token.claim": "true",
    "access.token.claim": "true",
    "userinfo.token.claim": "true",
    "introspection.token.claim": "true",
    "multivalued": "true",
    "claim.name": "groups",
    "jsonType.label": "String"
  }
}
EOF
}

ensure_client() {
  local client_id_var="$1"
  local client_file="$2"
  local client_id

  client_id="$(get_client_id "${!client_id_var}")"
  if [ -z "$client_id" ]; then
    /opt/keycloak/bin/kcadm.sh create clients -r "$KEYCLOAK_REALM" -f "$client_file" >/dev/null
    client_id="$(get_client_id "${!client_id_var}")"
  else
    /opt/keycloak/bin/kcadm.sh update "clients/$client_id" -r "$KEYCLOAK_REALM" -f "$client_file" >/dev/null
  fi

  echo "$client_id"
}

ensure_groups_mapper() {
  local client_id="$1"
  local mapper_id

  mapper_id="$(get_client_mapper_id "$client_id")"
  if [ -z "$mapper_id" ]; then
    /opt/keycloak/bin/kcadm.sh create "clients/$client_id/protocol-mappers/models" -r "$KEYCLOAK_REALM" -f /tmp/civitas-groups-mapper.json >/dev/null
  fi
}

get_user_id() {
  /opt/keycloak/bin/kcadm.sh get users -r "$KEYCLOAK_REALM" -q username="$1" | extract_first_id
}

ensure_group_membership() {
  local username="$1"
  local group_id="$2"
  local user_id

  # The portal backend creates the default dev user. On a fresh Keycloak volume it may not exist
  # yet, so a missing user only skips the membership; it must not block the stack.
  user_id="$(get_user_id "$username")"
  if [ -z "$user_id" ]; then
    echo "WARNING: Keycloak user '$username' not found in realm '$KEYCLOAK_REALM'; group membership skipped" >&2
    return 0
  fi

  /opt/keycloak/bin/kcadm.sh update "users/$user_id/groups/$group_id" -r "$KEYCLOAK_REALM" >/dev/null
}

require_env KEYCLOAK_INTERNAL_URL
require_env KEYCLOAK_REALM
require_env KEYCLOAK_ADMIN_USERNAME
require_env KEYCLOAK_ADMIN_PASSWORD
require_env KEYCLOAK_CLIENT_ID
require_env KEYCLOAK_CLIENT_NAME
require_env KEYCLOAK_CLIENT_SECRET
require_env CLIENT_PUBLIC_URL
require_env CLIENT_REDIRECT_PATH

wait_for_keycloak

write_client_file
write_groups_mapper_file

client_id="$(ensure_client KEYCLOAK_CLIENT_ID /tmp/civitas-client.json)"
ensure_groups_mapper "$client_id"

# Optional: a group that the client requires, with the default dev user as member.
if [ -n "${KEYCLOAK_CLIENT_GROUP:-}" ]; then
  group_id="$(ensure_group "$KEYCLOAK_CLIENT_GROUP")"
  if [ -n "${KEYCLOAK_DEFAULT_REALM_USER:-}" ]; then
    ensure_group_membership "$KEYCLOAK_DEFAULT_REALM_USER" "$group_id"
  fi
fi

echo "Keycloak client ${KEYCLOAK_CLIENT_ID} reconciled"
exit 0
