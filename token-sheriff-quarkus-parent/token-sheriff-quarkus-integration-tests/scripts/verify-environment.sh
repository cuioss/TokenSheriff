#!/bin/bash
# Checks the environment of the integration tests. It changes nothing in the project: it creates
# and rewrites no file there, and it starts no container. (The Maven wrapper it asks for its version
# downloads Maven into the user's home on a machine that has not run it before.) The TLS material is tracked in git; to replace it, run
# src/main/docker/certificates/generate-certificates.sh.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
PROJECT_DIR="$(dirname "$SCRIPT_DIR")"
ROOT_DIR="$(dirname "$(dirname "$PROJECT_DIR")")"
CERT_DIR="${PROJECT_DIR}/src/main/docker/certificates"
CERT_FILE="${CERT_DIR}/localhost.crt"
KEY_FILE="${CERT_DIR}/localhost.key"
TRUSTSTORE_FILE="${CERT_DIR}/localhost-truststore.p12"
TRUSTSTORE_PASSWORD="localhost-trust"
REGENERATE_HINT="Run src/main/docker/certificates/generate-certificates.sh and commit the three files."

fail() {
    echo "Error: $1" >&2
    exit 1
}

echo "Checking the environment of the integration tests"

echo "Checking Docker requirements..."
command -v docker &> /dev/null || fail "Docker is not installed or not in PATH"
docker compose version &> /dev/null || fail "Docker Compose v2 is not available"
echo "Docker: $(docker --version)"
echo "Docker Compose: $(docker compose version)"

echo "Checking certificate, key and truststore..."
# Without these tools nothing below can be checked: say so, and do not blame the files
for tool in openssl keytool; do
    command -v "${tool}" &> /dev/null || fail "${tool} is not installed or not in PATH; the certificate files were not checked"
done
for file in "${CERT_FILE}" "${KEY_FILE}" "${TRUSTSTORE_FILE}"; do
    [[ -f "${file}" ]] || fail "${file} is missing. ${REGENERATE_HINT}"
done

# The certificate must be valid for at least another day
openssl x509 -in "${CERT_FILE}" -noout -checkend 86400 > /dev/null \
    || fail "${CERT_FILE} has expired or expires within a day. ${REGENERATE_HINT}"

# Certificate and key must be one pair
cert_key="$(openssl x509 -in "${CERT_FILE}" -noout -pubkey | openssl sha256)"
private_key="$(openssl pkey -in "${KEY_FILE}" -pubout | openssl sha256)"
[[ "${cert_key}" == "${private_key}" ]] \
    || fail "${KEY_FILE} is not the key of ${CERT_FILE}. ${REGENERATE_HINT}"

# The containers that mount the directory run as another user, so the key must be readable by all
[[ -n "$(find "${KEY_FILE}" -perm -004)" ]] \
    || fail "${KEY_FILE} cannot be read by the container users. Run: chmod 644 ${KEY_FILE}"

# The truststore must hold this certificate
cert_fingerprint="$(openssl x509 -in "${CERT_FILE}" -noout -fingerprint -sha256 | cut -d= -f2)"
truststore_entries="$(keytool -list -keystore "${TRUSTSTORE_FILE}" -storetype PKCS12 -storepass "${TRUSTSTORE_PASSWORD}" 2>&1)" \
    || fail "${TRUSTSTORE_FILE} cannot be read with the test password: ${truststore_entries}. ${REGENERATE_HINT}"
grep -qF "${cert_fingerprint}" <<< "${truststore_entries}" \
    || fail "${TRUSTSTORE_FILE} does not trust ${CERT_FILE}. ${REGENERATE_HINT}"
echo "Certificate, key and truststore belong together; the certificate is valid until: $(openssl x509 -in "${CERT_FILE}" -noout -enddate | cut -d= -f2)"

echo "Checking Maven wrapper setup..."
[[ -f "${ROOT_DIR}/mvnw" ]] || fail "Maven wrapper (mvnw) not found at ${ROOT_DIR}/mvnw"
echo "Maven Wrapper: $(cd "${ROOT_DIR}" && ./mvnw --version | head -1)"

echo "Checking GraalVM native-image..."
if command -v native-image &> /dev/null; then
    echo "Native Image: $(native-image --version | head -1)"
else
    echo "Warning: native-image not found in PATH - the build uses the builder container"
fi

echo ""
echo "Environment check complete."
echo ""
echo "Next steps:"
echo "  ./scripts/start-integration-container.sh  # Start Docker containers"
echo "  ./scripts/stop-integration-container.sh   # Stop Docker containers"
