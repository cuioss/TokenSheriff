#!/bin/bash
# Generates the TLS material of the integration-test stack in one step: the self-signed certificate
# (localhost.crt), its private key (localhost.key) and the Java truststore that trusts the
# certificate (localhost-truststore.p12).
#
# The three files belong together and are tracked in git. This script replaces all of them, so
# commit the result or restore it with "git checkout -- ." in this directory. Nothing calls it
# during a build; scripts/verify-environment.sh only checks the files.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
CERT_DIR="${SCRIPT_DIR}"
CERT_FILE="${CERT_DIR}/localhost.crt"
KEY_FILE="${CERT_DIR}/localhost.key"
TRUSTSTORE_FILE="${CERT_DIR}/localhost-truststore.p12"
# Fixed: the application, the test JVM and the Dockerfiles open the truststore with this password
TRUSTSTORE_PASSWORD="localhost-trust"
CERT_DNAME="CN=localhost, OU=Integration Testing, O=Token-Sheriff, L=Berlin, ST=Berlin, C=DE"
CERT_VALIDITY=730
# The names the containers are reached by over TLS. Zitadel is served over plain HTTP and needs none.
CERT_SAN="dns:localhost,dns:keycloak,dns:dex,ip:127.0.0.1,ip:0.0.0.0"

WORK_DIR="$(mktemp -d)"
trap 'rm -rf "${WORK_DIR}"; rm -f "${CERT_DIR}"/*.new' EXIT
TEMP_KEYSTORE="${WORK_DIR}/keystore.p12"
TEMP_PASSWORD="temp-$(date +%s)"

echo "Generating certificate, key and truststore in ${CERT_DIR}"

# Everything is created in a scratch directory first, so a failed step leaves the tracked files as
# they were instead of a certificate without its key or a truststore of the certificate before.
keytool -genkeypair \
  -alias localhost \
  -keyalg RSA \
  -keysize 2048 \
  -validity "${CERT_VALIDITY}" \
  -dname "${CERT_DNAME}" \
  -ext "san=${CERT_SAN}" \
  -keystore "${TEMP_KEYSTORE}" \
  -storetype PKCS12 \
  -storepass "${TEMP_PASSWORD}" \
  -keypass "${TEMP_PASSWORD}"

keytool -exportcert \
  -alias localhost \
  -file "${WORK_DIR}/localhost.crt" \
  -keystore "${TEMP_KEYSTORE}" \
  -storetype PKCS12 \
  -storepass "${TEMP_PASSWORD}" \
  -rfc

openssl pkcs12 -in "${TEMP_KEYSTORE}" \
  -passin pass:"${TEMP_PASSWORD}" \
  -nodes \
  -nocerts \
  -out "${WORK_DIR}/localhost.key"

keytool -importcert \
  -alias localhost-ca \
  -file "${WORK_DIR}/localhost.crt" \
  -keystore "${WORK_DIR}/localhost-truststore.p12" \
  -storetype PKCS12 \
  -storepass "${TRUSTSTORE_PASSWORD}" \
  -noprompt \
  -trustcacerts

# The key is test material that is tracked in git, and the containers that mount this directory
# (Keycloak, Dex) run as another user than the one who owns the files: it must be readable by all.
chmod 644 "${WORK_DIR}/localhost.crt" "${WORK_DIR}/localhost.key" "${WORK_DIR}/localhost-truststore.p12"

# Copy all three beside their targets first: what can fail (no space, no permission) fails here,
# before a tracked file is replaced. The three renames that follow stay within one directory.
for target in "${CERT_FILE}" "${KEY_FILE}" "${TRUSTSTORE_FILE}"; do
    cp -p "${WORK_DIR}/$(basename "${target}")" "${target}.new"
done
for target in "${CERT_FILE}" "${KEY_FILE}" "${TRUSTSTORE_FILE}"; do
    mv -f "${target}.new" "${target}"
done

echo "Generated:"
echo "  - localhost.crt: certificate, valid for ${CERT_VALIDITY} days"
echo "  - localhost.key: its private key, readable by the container users"
echo "  - localhost-truststore.p12: truststore holding the certificate"
echo "Subject: ${CERT_DNAME}"
echo "SAN: ${CERT_SAN}"
