#!/usr/bin/env bash
# Fetch SQLCipher for Android (and its Java dependencies) for the clipboard DB.
#
# Why: this repository keeps source-only. The SQLCipher jar and native library
# are not committed; they are downloaded locally, like fetch-libs.sh.
#
# Usage:
#   ./scripts/fetch-sqlcipher.sh
#   HTTPS_PROXY=http://127.0.0.1:7897 ./scripts/fetch-sqlcipher.sh
set -euo pipefail

PROJ="$(cd "$(dirname "$0")/.." && pwd)"
JAR_DEST="$PROJ/libs/sqlcipher"
SO_DEST="$PROJ/libs/arm64-v8a"
CACHE="$PROJ/.cache/sqlcipher"

SQLCIPHER_VERSION="${SQLCIPHER_VERSION:-4.21.0}"
SQLITE_VERSION="${SQLITE_VERSION:-2.7.0}"
KOTLIN_VERSION="${KOTLIN_VERSION:-2.2.10}"
ANNOTATION_VERSION="${ANNOTATION_VERSION:-1.9.1}"

SQLCIPHER_AAR="sqlcipher-android-${SQLCIPHER_VERSION}.aar"
SQLITE_AAR="sqlite-android-${SQLITE_VERSION}.aar"
KOTLIN_JAR="kotlin-stdlib-${KOTLIN_VERSION}.jar"
ANNOTATION_JAR="annotation-${ANNOTATION_VERSION}.jar"

SQLCIPHER_URL="https://repo1.maven.org/maven2/net/zetetic/sqlcipher-android/${SQLCIPHER_VERSION}/${SQLCIPHER_AAR}"
SQLITE_URL="https://dl.google.com/dl/android/maven2/androidx/sqlite/sqlite-android/${SQLITE_VERSION}/${SQLITE_AAR}"
KOTLIN_URL="https://repo1.maven.org/maven2/org/jetbrains/kotlin/kotlin-stdlib/${KOTLIN_VERSION}/${KOTLIN_JAR}"
ANNOTATION_URL="https://dl.google.com/dl/android/maven2/androidx/annotation/annotation/${ANNOTATION_VERSION}/${ANNOTATION_JAR}"

mkdir -p "$JAR_DEST" "$SO_DEST" "$CACHE"

fetch() {
    local url="$1" dest="$2"
    if [ ! -f "$dest" ]; then
        echo "Downloading $(basename "$dest") ..."
        curl -L --fail --retry 3 --retry-delay 2 -o "$dest" "$url"
    fi
}

fetch "$SQLCIPHER_URL" "$CACHE/$SQLCIPHER_AAR"
fetch "$SQLITE_URL" "$CACHE/$SQLITE_AAR"
fetch "$KOTLIN_URL" "$CACHE/$KOTLIN_JAR"
fetch "$ANNOTATION_URL" "$CACHE/$ANNOTATION_JAR"

echo "Extracting SQLCipher classes and native library ..."
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

unzip -p "$CACHE/$SQLCIPHER_AAR" classes.jar > "$JAR_DEST/sqlcipher-android.jar"
unzip -p "$CACHE/$SQLCIPHER_AAR" jni/arm64-v8a/libsqlcipher.so > "$SO_DEST/libsqlcipher.so"
unzip -p "$CACHE/$SQLITE_AAR" classes.jar > "$JAR_DEST/androidx-sqlite.jar"
cp "$CACHE/$KOTLIN_JAR" "$JAR_DEST/kotlin-stdlib.jar"
cp "$CACHE/$ANNOTATION_JAR" "$JAR_DEST/androidx-annotation.jar"

for f in "$JAR_DEST/sqlcipher-android.jar" "$JAR_DEST/androidx-sqlite.jar" \
         "$JAR_DEST/kotlin-stdlib.jar" "$JAR_DEST/androidx-annotation.jar" \
         "$SO_DEST/libsqlcipher.so"; do
    if [ ! -s "$f" ]; then
        echo "ERROR: missing or empty: $f" >&2
        exit 1
    fi
done

echo "OK: $JAR_DEST"
ls -lh "$JAR_DEST" "$SO_DEST/libsqlcipher.so"
if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$JAR_DEST/sqlcipher-android.jar" "$SO_DEST/libsqlcipher.so"
fi
