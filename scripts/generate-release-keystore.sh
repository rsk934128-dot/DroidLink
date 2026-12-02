#!/usr/bin/env bash
set -euo pipefail

KEYSTORE_FILE="${1:-my-upload-key.jks}"
ALIAS="upload"

if [ -f "${KEYSTORE_FILE}" ]; then
  echo "Error: ${KEYSTORE_FILE} already exists. Pass a different filename or remove it first."
  exit 1
fi

read -r -s -p "Enter keystore password (min 6 chars): " STORE_PASS
echo ""
read -r -s -p "Confirm password: " STORE_PASS_CONFIRM
echo ""

if [ "${STORE_PASS}" != "${STORE_PASS_CONFIRM}" ] || [ "${#STORE_PASS}" -lt 6 ]; then
  echo "Error: Passwords must match and be at least 6 characters."
  exit 1
fi

keytool -genkeypair -v \
  -keystore "${KEYSTORE_FILE}" \
  -alias "${ALIAS}" \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000 \
  -storepass "${STORE_PASS}" \
  -keypass "${STORE_PASS}" \
  -dname "CN=DroidLink, OU=Mobile, O=DroidLink, L=Dhaka, C=BD"

echo ""
echo "✅ Keystore created: ${KEYSTORE_FILE} (alias: ${ALIAS})"
echo ""
echo "=== Copy this base64 string into GitHub Secret: ANDROID_KEYSTORE_BASE64 ==="
if base64 --help 2>&1 | grep -q '\-w'; then
  base64 -w 0 "${KEYSTORE_FILE}"
else
  base64 "${KEYSTORE_FILE}" | tr -d '\n'
fi
echo ""
echo "==========================================================================="
echo "Also add these GitHub Secrets (Settings → Secrets and variables → Actions):"
echo "  - ANDROID_KEYSTORE_BASE64 : (above string)"
echo "  - STORE_PASSWORD          : (your keystore password)"
echo "  - KEY_PASSWORD            : (your keystore password)"
echo ""
echo "⚠️ Keep ${KEYSTORE_FILE} backed up safely and NEVER commit it to Git!"
