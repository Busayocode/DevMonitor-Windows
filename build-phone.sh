#!/system/bin/sh
# DevMonitor phone-safe Gradle build helper.
#
# Release usage:
#   sh build-phone.sh assembleRelease --console=plain
#
# Release signing is supplied interactively through environment-backed Gradle
# properties. Passwords are never written to gradle.properties or this script.

set -eu

PROJECT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
cd "$PROJECT_DIR"

if [ ! -f "./gradlew" ]; then
  echo "ERROR: ./gradlew was not found in $PROJECT_DIR" >&2
  exit 1
fi

# Android Code Studio / ARM64 AAPT2 locations used by the established phone build.
AAPT2=""
for candidate in \
  "${AAPT2_PATH:-}" \
  "$HOME/.androidide/aapt2" \
  "${PREFIX:-}/bin/aapt2" \
  "/data/data/com.tom.rv2ide/files/usr/bin/aapt2" \
  "/data/data/com.tom.rv2ide/files/home/.androidide/aapt2" \
  "/data/user/0/com.tom.rv2ide/files/usr/bin/aapt2" \
  "/data/user/0/com.tom.rv2ide/files/home/.androidide/aapt2"
do
  if [ -n "$candidate" ] && [ -x "$candidate" ]; then
    AAPT2="$candidate"
    break
  fi
done

if [ -z "$AAPT2" ]; then
  echo "ERROR: ARM-compatible AAPT2 was not found." >&2
  echo "Checked the standard Android Code Studio/phone locations." >&2
  echo "If necessary, set AAPT2_PATH to the ARM-compatible aapt2 binary." >&2
  exit 1
fi

IS_RELEASE=0
for arg in "$@"; do
  case "$arg" in
    assembleRelease|bundleRelease|:app:assembleRelease|:app:bundleRelease|*Release*)
      IS_RELEASE=1
      ;;
  esac
done

# Known release identity. The keystore itself was inspected and confirmed to be
# JKS with alias fieldpulse-release.
RELEASE_STORE_FILE="${RELEASE_STORE_FILE:-/storage/emulated/0/Download/1app/fieldpulse-release.jks}"
RELEASE_KEY_ALIAS="${RELEASE_KEY_ALIAS:-fieldpulse-release}"

if [ "$IS_RELEASE" -eq 1 ]; then
  EXPECTED_DRIVE_REPORT_FOLDER_ID="1d2mCmBiFgQXoIYHAvgjXAD_JgSvITbwI"
  CONFIGURED_DRIVE_REPORT_FOLDER_ID="$(sed -n 's/^DRIVE_REPORT_FOLDER_ID=//p' "$PROJECT_DIR/gradle.properties" | tail -n 1)"
  if [ "$CONFIGURED_DRIVE_REPORT_FOLDER_ID" != "$EXPECTED_DRIVE_REPORT_FOLDER_ID" ]; then
    echo "ERROR: Online Reports folder ID does not match the confirmed company reports folder." >&2
    echo "Update DRIVE_REPORT_FOLDER_ID in the top-level gradle.properties before building." >&2
    exit 1
  fi
  if [ ! -f "$RELEASE_STORE_FILE" ]; then
    echo "ERROR: Release keystore not found:" >&2
    echo "  $RELEASE_STORE_FILE" >&2
    exit 1
  fi

  # Ask for the two release passwords only if they were not already supplied by
  # the caller. read -s prevents either password from being echoed on screen.
  if [ -z "${ORG_GRADLE_PROJECT_RELEASE_STORE_PASSWORD:-}" ]; then
    printf "Enter keystore password: "
    stty -echo 2>/dev/null || true
    IFS= read -r RELEASE_STORE_PASSWORD
    stty echo 2>/dev/null || true
    printf "\n"
    export ORG_GRADLE_PROJECT_RELEASE_STORE_PASSWORD="$RELEASE_STORE_PASSWORD"
    unset RELEASE_STORE_PASSWORD
  fi

  if [ -z "${ORG_GRADLE_PROJECT_RELEASE_KEY_PASSWORD:-}" ]; then
    printf "Enter key password: "
    stty -echo 2>/dev/null || true
    IFS= read -r RELEASE_KEY_PASSWORD
    stty echo 2>/dev/null || true
    printf "\n"
    export ORG_GRADLE_PROJECT_RELEASE_KEY_PASSWORD="$RELEASE_KEY_PASSWORD"
    unset RELEASE_KEY_PASSWORD
  fi

  export ORG_GRADLE_PROJECT_RELEASE_STORE_FILE="$RELEASE_STORE_FILE"
  export ORG_GRADLE_PROJECT_RELEASE_KEY_ALIAS="$RELEASE_KEY_ALIAS"

  # Match the proven manual setup: put DRIVE_REPORT_API_KEY in the TOP-LEVEL
  # gradle.properties before Gradle starts. The original file is restored after
  # the build (success or failure), so the key is never retained in the source ZIP.
  if [ -n "${ORG_GRADLE_PROJECT_DRIVE_REPORT_API_KEY:-}" ]; then
    DRIVE_REPORT_API_KEY_VALUE="$ORG_GRADLE_PROJECT_DRIVE_REPORT_API_KEY"
  elif [ -n "${DRIVE_REPORT_API_KEY:-}" ]; then
    DRIVE_REPORT_API_KEY_VALUE="$DRIVE_REPORT_API_KEY"
  else
    printf "Enter Google Drive API key (input hidden): "
    stty -echo 2>/dev/null || true
    IFS= read -r DRIVE_REPORT_API_KEY_VALUE
    stty echo 2>/dev/null || true
    printf "\n"
  fi
  if [ -z "$DRIVE_REPORT_API_KEY_VALUE" ]; then
    echo "ERROR: Google Drive API key is empty; release build stopped." >&2
    exit 1
  fi

  umask 077
  GRADLE_PROPERTIES_BACKUP=$(mktemp "${TMPDIR:-/tmp}/devmonitor-gradle-properties.XXXXXX")
  cp -p "$PROJECT_DIR/gradle.properties" "$GRADLE_PROPERTIES_BACKUP"
  restore_gradle_properties() {
    cp -p "$GRADLE_PROPERTIES_BACKUP" "$PROJECT_DIR/gradle.properties"
    rm -f "$GRADLE_PROPERTIES_BACKUP"
  }
  trap restore_gradle_properties EXIT
  trap 'exit 129' HUP
  trap 'exit 130' INT
  trap 'exit 143' TERM

  FILTERED_PROPERTIES=$(mktemp "${TMPDIR:-/tmp}/devmonitor-gradle-filtered.XXXXXX")
  sed '/^[[:space:]]*DRIVE_REPORT_API_KEY[[:space:]]*=/d' "$PROJECT_DIR/gradle.properties" > "$FILTERED_PROPERTIES"
  cat "$FILTERED_PROPERTIES" > "$PROJECT_DIR/gradle.properties"
  rm -f "$FILTERED_PROPERTIES"
  printf 'DRIVE_REPORT_API_KEY=%s\n' "$DRIVE_REPORT_API_KEY_VALUE" >> "$PROJECT_DIR/gradle.properties"
  chmod 600 "$PROJECT_DIR/gradle.properties"
fi

# Pass the ARM-compatible AAPT2 to Gradle. All remaining arguments are forwarded
# unchanged so the established command continues to work exactly as before.
set +e
sh ./gradlew "-Pandroid.aapt2FromMavenOverride=$AAPT2" "$@"
GRADLE_STATUS=$?
set -e

# Confirm the release BuildConfig received the same value written to the
# top-level properties file. Never print the key itself.
if [ "$IS_RELEASE" -eq 1 ] && [ "$GRADLE_STATUS" -eq 0 ]; then
  BUILD_CONFIG_FOUND=0
  while IFS= read -r generated_config; do
    if grep -Fq "$DRIVE_REPORT_API_KEY_VALUE" "$generated_config"; then
      BUILD_CONFIG_FOUND=1
      break
    fi
  done <<EOF
$(find "$PROJECT_DIR/app/build/generated" -type f -name 'BuildConfig.java' 2>/dev/null)
EOF
  if [ "$BUILD_CONFIG_FOUND" -ne 1 ]; then
    echo "ERROR: Gradle completed, but the generated BuildConfig does not contain the configured Online Reports API key." >&2
    unset DRIVE_REPORT_API_KEY_VALUE
    exit 1
  fi
  echo "Online Reports API key verified in generated release configuration (value hidden)."
  unset DRIVE_REPORT_API_KEY_VALUE
fi

exit "$GRADLE_STATUS"
