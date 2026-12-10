#!/usr/bin/env bash
set -euo pipefail

require_env() {
  local name="$1"
  if [ -z "${!name:-}" ]; then
    echo "Missing required environment variable: $name" >&2
    exit 1
  fi
}

# Writes one password-file entry as a bcrypt hash. Trino checks a PBKDF2 entry with HMAC-SHA1, so
# the dev setup uses bcrypt instead. The bcrypt library ships with Trino's password plugin.
generate_password_file_entry() {
  cat > /tmp/GenerateTrinoPassword.java <<'JAVA'
import at.favre.lib.crypto.bcrypt.BCrypt;

public class GenerateTrinoPassword {
  public static void main(String[] args) {
    String username = args[0];
    String password = args[1];
    String hash = BCrypt.with(BCrypt.Version.VERSION_2Y).hashToString(12, password.toCharArray());
    System.out.println(username + ":" + hash);
  }
}
JAVA

  local plugin_dir=/usr/lib/trino/plugin/password-authenticators
  local classpath
  classpath="$(ls "$plugin_dir"/at.favre.lib_bcrypt-*.jar):$(ls "$plugin_dir"/at.favre.lib_bytes-*.jar)"
  javac -cp "$classpath" -d /tmp /tmp/GenerateTrinoPassword.java
  java -cp "/tmp:$classpath" GenerateTrinoPassword "$TRINO_SUPERSET_SERVICE_USER" "$TRINO_SUPERSET_SERVICE_PASSWORD"
}

require_env TRINO_PUBLIC_URL
require_env TRINO_INTERNAL_SHARED_SECRET
require_env TRINO_TLS_KEYSTORE_PASSWORD
require_env TRINO_SUPERSET_SERVICE_USER
require_env TRINO_SUPERSET_SERVICE_PASSWORD
require_env KEYCLOAK_INTERNAL_URL
require_env KEYCLOAK_PUBLIC_URL
require_env KEYCLOAK_REALM
require_env KEYCLOAK_TRINO_CLIENT_ID
require_env KEYCLOAK_TRINO_CLIENT_SECRET
require_env FROST_DB_HOST
require_env FROST_DB_PORT
require_env FROST_DB_NAME
require_env FROST_TRINO_READER_PASSWORD
require_env GEODATA_DB_HOST
require_env GEODATA_DB_PORT
require_env GEODATA_DB_NAME
require_env GEODATA_DB_USER
require_env GEODATA_DB_PASSWORD

TRINO_PUBLIC_HOST_PORT="${TRINO_PUBLIC_URL#*://}"
TRINO_PUBLIC_HOST_PORT="${TRINO_PUBLIC_HOST_PORT%%/*}"
TRINO_PUBLIC_HOST="${TRINO_PUBLIC_HOST_PORT%%:*}"

mkdir -p /data/trino/tls /etc/trino/catalog
rm -f /etc/trino/catalog/civitas.properties /etc/trino/catalog/frost.properties

if [ ! -f /data/trino/tls/trino.p12 ]; then
  keytool -genkeypair \
    -alias trino \
    -keyalg RSA \
    -keysize 2048 \
    -validity 3650 \
    -storetype PKCS12 \
    -keystore /data/trino/tls/trino.p12 \
    -storepass "$TRINO_TLS_KEYSTORE_PASSWORD" \
    -keypass "$TRINO_TLS_KEYSTORE_PASSWORD" \
    -dname "CN=${TRINO_PUBLIC_HOST}, OU=Development, O=CIVITAS, L=Local, ST=Local, C=DE" \
    -ext "SAN=dns:${TRINO_PUBLIC_HOST},dns:localhost,dns:trino,ip:127.0.0.1"
fi

cat > /etc/trino/node.properties <<EOF
node.environment=civitas_core_dev
node.data-dir=/data/trino
EOF

# This local single-node coordinator is capped at 2 GiB by Compose. Keep the JVM
# heap below that ceiling to leave room for Trino's native/off-heap allocations.
cat > /etc/trino/jvm.config <<'EOF'
-server
-Xmx1024M
-XX:InitialRAMPercentage=50
-XX:MaxRAMPercentage=70
-XX:G1HeapRegionSize=32M
-XX:+ExplicitGCInvokesConcurrent
-XX:+ExitOnOutOfMemoryError
-XX:+HeapDumpOnOutOfMemoryError
-XX:-OmitStackTraceInFastThrow
-XX:ReservedCodeCacheSize=256M
-Djdk.attach.allowAttachSelf=true
-Djdk.nio.maxCachedBufferSize=2000000
--add-modules=jdk.incubator.vector
EOF

cat > /etc/trino/config.properties <<EOF
coordinator=true
node-scheduler.include-coordinator=true
http-server.http.enabled=false
http-server.https.enabled=true
http-server.https.port=8446
http-server.https.keystore.path=/data/trino/tls/trino.p12
http-server.https.keystore.key=${TRINO_TLS_KEYSTORE_PASSWORD}
http-server.authentication.type=password,oauth2
http-server.authentication.oauth2.issuer=${KEYCLOAK_PUBLIC_URL}/realms/${KEYCLOAK_REALM}
http-server.authentication.oauth2.auth-url=${KEYCLOAK_PUBLIC_URL}/realms/${KEYCLOAK_REALM}/protocol/openid-connect/auth
http-server.authentication.oauth2.token-url=${KEYCLOAK_INTERNAL_URL}/realms/${KEYCLOAK_REALM}/protocol/openid-connect/token
http-server.authentication.oauth2.jwks-url=${KEYCLOAK_INTERNAL_URL}/realms/${KEYCLOAK_REALM}/protocol/openid-connect/certs
http-server.authentication.oauth2.end-session-url=${KEYCLOAK_PUBLIC_URL}/realms/${KEYCLOAK_REALM}/protocol/openid-connect/logout
http-server.authentication.oauth2.client-id=${KEYCLOAK_TRINO_CLIENT_ID}
http-server.authentication.oauth2.client-secret=${KEYCLOAK_TRINO_CLIENT_SECRET}
http-server.authentication.oauth2.state-key=${TRINO_INTERNAL_SHARED_SECRET}
http-server.authentication.oauth2.principal-field=sub
http-server.authentication.oauth2.scopes=openid
http-server.authentication.oauth2.oidc.discovery=false
web-ui.authentication.type=oauth2
internal-communication.https.required=true
internal-communication.shared-secret=${TRINO_INTERNAL_SHARED_SECRET}
discovery.uri=https://127.0.0.1:8446
EOF

cat > /etc/trino/password-authenticator.properties <<EOF
password-authenticator.name=file
file.password-file=/etc/trino/password.db
EOF

cat > /etc/trino/access-control.properties <<EOF
access-control.name=opa
opa.policy.uri=http://civitas-opa:8181/v1/data/civitas/trino/allow
# Keep row-filter configuration on the plugin's opa.policy.row-filters-uri property.
opa.policy.row-filters-uri=http://civitas-opa:8181/v1/data/civitas/trino/row_filters/result
opa.log-requests=true
EOF

generate_password_file_entry > /etc/trino/password.db

# Connects as frost_trino_reader, a least-privilege role that can read only the per-dataset views
# (see dev-environment/frost/migrations/01-create-scoped-views.sql) — not FROST-Server's own app
# user, which has full read-write access to every project's raw tables. OPA checks the CORE dataset
# encoded in each view schema, as it does for PostGIS dataset schemas.
cat > /etc/trino/catalog/sensordata.properties <<EOF
connector.name=postgresql
connection-url=jdbc:postgresql://${FROST_DB_HOST}:${FROST_DB_PORT}/${FROST_DB_NAME}
connection-user=frost_trino_reader
connection-password=${FROST_TRINO_READER_PASSWORD}
case-insensitive-name-matching=true
unsupported-type-handling=CONVERT_TO_VARCHAR
EOF

# Connects as postgis_trino_reader, a least-privilege role that can read only the readable dataset
# views (see dev-environment/postgres/initdb/03-create-postgis-trino-reader.sh) — not GeoServer's
# account, which can read every table of every dataset. OPA checks the CORE dataset of each schema.
cat > /etc/trino/catalog/geodata.properties <<EOF
connector.name=postgresql
connection-url=jdbc:postgresql://${GEODATA_DB_HOST}:${GEODATA_DB_PORT}/${GEODATA_DB_NAME}
connection-user=${GEODATA_DB_USER}
connection-password=${GEODATA_DB_PASSWORD}
case-insensitive-name-matching=true
unsupported-type-handling=CONVERT_TO_VARCHAR
EOF

# The image's own command (Trino 484 has no run-trino script).
exec /usr/lib/trino/bin/launcher run --etc-dir /etc/trino
