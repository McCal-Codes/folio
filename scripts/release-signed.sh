#!/usr/bin/env bash
# Builds a signed Folio release: dist/Folio-<version>/ with the APK, SHA256SUMS.txt, the signing certificate and
# the release's feature wall if there is one (FOLIO_WALL, or folio-marketing/walls/<version>/).
# Needs FOLIO_RELEASE_STORE_FILE (outside the repo), FOLIO_RELEASE_STORE_PASSWORD, FOLIO_RELEASE_KEY_ALIAS and
# FOLIO_RELEASE_KEY_PASSWORD in the environment. GitHub attaches the source code to every release on its own.
set -euo pipefail

repository_root=$(cd "$(dirname "$0")/.." && pwd -P)
version=$(sed -n 's/^val folioVersion = "\(.*\)"$/\1/p' "$repository_root/app/build.gradle.kts")
if [[ -z "$version" ]]; then
    echo "Could not read folioVersion from app/build.gradle.kts." >&2
    exit 1
fi
output_dir=${1:-"$repository_root/dist/Folio-$version"}

# REL-10, REL-15, REL-16 (docs/standards/releases.md): a version number means one build. Refuse to make a second one
# under a number that has already been published, and refuse to build a stable release whose notes still say they
# are unwritten. Set FOLIO_SKIP_RELEASE_CHECKS=1 to build anyway, for a test build that will never be published.
if [[ "${FOLIO_SKIP_RELEASE_CHECKS:-}" != 1 ]]; then
    # A tag on this very commit is fine: the bump is tagged when it merges, and building from that tag is the build
    # the tag names. A tag anywhere else means the number already means a different build.
    if tagged=$(git -C "$repository_root" rev-parse --verify --quiet "refs/tags/v$version^{commit}"); then
        if [[ "$tagged" != "$(git -C "$repository_root" rev-parse HEAD)" ]]; then
            echo "Tag v$version already exists on ${tagged:0:7}, not on this commit, so the number means another build." >&2
            echo "Build from that tag, or move folioVersion on (REL-16)." >&2
            exit 1
        fi
    fi
    released_version=${version%%-*}
    if ! grep -qE "^## \\[$released_version\\]" "$repository_root/CHANGELOG.md"; then
        echo "CHANGELOG.md has no section for $released_version. Write the notes before the build (REL-7)." >&2
        exit 1
    fi
    if [[ "$version" != *-* ]] && grep -qE "^## \\[$released_version\\] - Unreleased" "$repository_root/CHANGELOG.md"; then
        echo "CHANGELOG.md still says [$released_version] - Unreleased." >&2
        echo "A stable release is dated in the version-bump commit (REL-10). A beta may be built with it undated." >&2
        exit 1
    fi
    if [[ -n "$(git -C "$repository_root" status --porcelain)" ]]; then
        echo "The working tree has uncommitted changes, so nobody could rebuild this APK from a commit." >&2
        echo "Commit or stash them first, or set FOLIO_SKIP_RELEASE_CHECKS=1 for a build you will not publish." >&2
        exit 1
    fi
fi

for variable_name in FOLIO_RELEASE_STORE_FILE FOLIO_RELEASE_STORE_PASSWORD FOLIO_RELEASE_KEY_ALIAS FOLIO_RELEASE_KEY_PASSWORD; do
    if [[ -z "${!variable_name:-}" ]]; then
        echo "Missing required release signing variable: $variable_name" >&2
        exit 1
    fi
done
if [[ ! -f "$FOLIO_RELEASE_STORE_FILE" ]]; then
    echo "FOLIO_RELEASE_STORE_FILE does not point to a file." >&2
    exit 1
fi
store_directory=$(cd "$(dirname "$FOLIO_RELEASE_STORE_FILE")" && pwd -P)
store_file="$store_directory/$(basename "$FOLIO_RELEASE_STORE_FILE")"
case "$store_file" in
    "$repository_root"/*)
        echo "The release keystore must be stored outside the repository." >&2
        exit 1
        ;;
esac
# A Windows path (C:\x or C:/x) is absolute too; Git Bash only knows it as /c/x, and taking it for a relative one made
# "$PWD/C:/..." and broke the signing of 0.6.9-beta.2 at the last step.
if [[ "$output_dir" =~ ^[A-Za-z]:[\\/] ]] && command -v cygpath >/dev/null 2>&1; then
    output_dir=$(cygpath -u "$output_dir")
fi
if [[ "$output_dir" != /* ]]; then
    output_dir="$PWD/$output_dir"
fi
if [[ -e "$output_dir" ]]; then
    echo "Refusing to replace existing release output: $output_dir" >&2
    exit 1
fi

# apksigner ships with the Android SDK build tools; use the newest installed version.
sdk_dir=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
if [[ -z "$sdk_dir" && -f "$repository_root/local.properties" ]]; then
    sdk_dir=$(sed -n 's/^sdk\.dir=//p' "$repository_root/local.properties")
fi
[[ -n "$sdk_dir" ]] || sdk_dir=${LOCALAPPDATA:+$LOCALAPPDATA/Android/Sdk}
# Windows ships it as apksigner.bat.
apksigner=$(ls -d "$sdk_dir"/build-tools/*/apksigner "$sdk_dir"/build-tools/*/apksigner.bat 2>/dev/null | sort -V | tail -1 || true)
if [[ -z "$apksigner" ]]; then
    echo "apksigner not found. Set ANDROID_HOME to your Android SDK." >&2
    exit 1
fi

"$repository_root/scripts/gradle.sh" :app:assembleRelease
apk_source="$repository_root/app/build/outputs/apk/release/app-release.apk"
if [[ ! -f "$apk_source" ]]; then
    echo "Signed release APK was not produced at the expected path." >&2
    exit 1
fi
# REL-32: past 256 registers in one method, R8 has written code that ART rejects at launch. This needs no device; the
# launch itself is tools/launch-check-fast.sh, run before tagging.
python=$(command -v python3 || command -v python || true)
if [[ -z "$python" ]]; then
    echo "python3 not found, and tools/check-dex-registers.py needs it." >&2
    exit 1
fi
ANDROID_HOME="$sdk_dir" "$python" "$repository_root/tools/check-dex-registers.py" --variant release

# R8 renames the code in a release build, and only this file turns a tester's stack trace back into names. It is kept
# beside the release folder, not inside it: publish-beta.ps1 and tools/announce-release.mjs take their files from that
# folder, and the mapping must never be uploaded.
mapping_source="$repository_root/app/build/outputs/mapping/release/mapping.txt"
if grep -q 'isMinifyEnabled = true' "$repository_root/app/build.gradle.kts" && [[ ! -s "$mapping_source" ]]; then
    echo "R8 is on for release, but its mapping file is missing or empty at $mapping_source." >&2
    echo "Without it a tester's obfuscated stack trace cannot be read, so the release is not made." >&2
    exit 1
fi

output_parent=$(dirname "$output_dir")
mkdir -p "$output_parent"
staging_dir=$(mktemp -d "$output_parent/.folio-release.XXXXXX")
cleanup() { rm -rf "$staging_dir"; }
trap cleanup EXIT

package_dir="$staging_dir/$(basename "$output_dir")"
mkdir -p "$package_dir"
apk_name="Folio-$version.apk"
cp -p "$apk_source" "$package_dir/$apk_name"

# Fails if the APK isn't properly signed; the certificate digest lets people check updates come from the same key.
# apksigner.bat on Windows reads JAVA_HOME itself, as a Windows path. gradle.sh finds a JDK only for its own process,
# so a JAVA_HOME that isn't a folder (this PC's points at an uninstalled JDK 21) is looked up the same way here.
if [[ "$apksigner" == *.bat ]] && command -v cygpath >/dev/null 2>&1; then
    signer_java=${JAVA_HOME:-}
    if [[ ! -d "$signer_java" ]]; then
        for jdk in '/c/Program Files/Eclipse Adoptium'/jdk-17* '/c/Program Files/Android/Android Studio/jbr'; do
            if [[ -d "$jdk" ]]; then signer_java=$jdk; break; fi
        done
    fi
    JAVA_HOME=$(cygpath -w "$signer_java") "$apksigner" verify --print-certs "$package_dir/$apk_name" > "$package_dir/signing-certificate.txt"
else
    "$apksigner" verify --print-certs "$package_dir/$apk_name" > "$package_dir/signing-certificate.txt"
fi

if command -v sha256sum >/dev/null 2>&1; then
    # Git Bash marks binary mode with "*name"; the published SHA256SUMS.txt files use the usual two spaces.
    (cd "$package_dir" && sha256sum "$apk_name" | sed 's/ \*/  /' > SHA256SUMS.txt)
else
    (cd "$package_dir" && shasum -a 256 "$apk_name" > SHA256SUMS.txt)
fi

# The release's feature wall, if one has been made. It travels with the build because REL-30 says a published
# picture comes from the release it describes, and because tools/announce-release.mjs uploads whatever asset here
# has "wall" in its name. Set FOLIO_WALL to point at one directly, or keep them in folio-marketing/walls/<version>/.
wall_source=${FOLIO_WALL:-}
if [[ -z "$wall_source" ]]; then
    walls_dir=${FOLIO_MARKETING_DIR:-"$repository_root/../folio-marketing"}/walls/$version
    if [[ -d "$walls_dir" ]]; then
        wall_source=$(find "$walls_dir" -maxdepth 1 -type f \
            \( -iname '*.jpg' -o -iname '*.jpeg' -o -iname '*.png' -o -iname '*.webp' \) | sort | head -1)
    fi
fi
if [[ -n "$wall_source" && -f "$wall_source" ]]; then
    wall_name="Folio-$version-wall.${wall_source##*.}"
    cp -p "$wall_source" "$package_dir/$wall_name"
    wall_bytes=$(wc -c < "$package_dir/$wall_name" | tr -d ' ')
    echo "Feature wall: $wall_name ($((wall_bytes / 1024)) KB), from $wall_source"
    # Discord takes 10 MB on an unboosted server, so a wall past 8 is one the release post will leave behind.
    if (( wall_bytes > 8 * 1024 * 1024 )); then
        echo "  Warning: over 8 MB, so the Discord announcement will post without it." >&2
    fi
else
    echo "No feature wall for $version, so the release will carry none (looked in ${FOLIO_WALL:-$walls_dir})."
fi

mv "$package_dir" "$output_dir"
trap - EXIT
rm -rf "$staging_dir"
if [[ -s "$mapping_source" ]]; then
    mapping_dir="$output_dir-mapping"
    mkdir -p "$mapping_dir"
    cp -p "$mapping_source" "$mapping_dir/Folio-$version-mapping.txt"
    echo "R8 mapping kept at $mapping_dir/Folio-$version-mapping.txt (not part of the release)"
fi
echo "Signed release created at $output_dir"
grep "SHA-256" "$output_dir/signing-certificate.txt" || true
