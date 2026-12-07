#!/usr/bin/env bash
set -euo pipefail

REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
GRADLE_FILE="$REPO_DIR/app/build.gradle.kts"
WEB_DIR="/var/www/html/downloads"
INDEX_FILE="$WEB_DIR/index.html"
APK_OUT="$REPO_DIR/app/build/outputs/apk/release/app-release.apk"
DOMAIN_URL="https://apps.azeez-tech.com"

BUMP=false
SKIP_BUILD=false
for arg in "$@"; do
  case "$arg" in
    --bump) BUMP=true ;;
    --skip-build) SKIP_BUILD=true ;;
    *)
      echo "Usage: $0 [--bump] [--skip-build]" >&2
      exit 1
      ;;
  esac
done

cd "$REPO_DIR"

if $BUMP; then
  python3 - "$GRADLE_FILE" <<'PY'
import re, sys
path = sys.argv[1]
text = open(path, encoding="utf-8").read()
vc_m = re.search(r'versionCode\s*=\s*(\d+)', text)
vn_m = re.search(r'versionName\s*=\s*"(\d+)\.(\d+)\.(\d+)"', text)
if not vc_m or not vn_m:
    raise SystemExit("Could not parse versionCode/versionName")
new_vc = int(vc_m.group(1)) + 1
maj, min_, pat = int(vn_m.group(1)), int(vn_m.group(2)), int(vn_m.group(3)) + 1
new_vn = f"{maj}.{min_}.{pat}"
text = re.sub(r'versionCode\s*=\s*\d+', f'versionCode = {new_vc}', text, count=1)
text = re.sub(r'versionName\s*=\s*"[^"]+"', f'versionName = "{new_vn}"', text, count=1)
open(path, "w", encoding="utf-8").write(text)
print(f"Bumped to v{new_vn} (versionCode {new_vc})")
PY
fi

VERSION_NAME="$(sed -n 's/.*versionName = "\([^"]*\)".*/\1/p' "$GRADLE_FILE" | head -n1)"
VERSION_CODE="$(sed -n 's/.*versionCode = \([0-9]*\).*/\1/p' "$GRADLE_FILE" | head -n1)"
if [[ -z "$VERSION_NAME" || -z "$VERSION_CODE" ]]; then
  echo "Failed to read versionName/versionCode from $GRADLE_FILE" >&2
  exit 1
fi

if ! $SKIP_BUILD; then
  echo "==> Running tests and building release APK for v$VERSION_NAME ($VERSION_CODE)..."
  ./gradlew clean testReleaseUnitTest assembleRelease
fi

if [[ ! -f "$APK_OUT" ]]; then
  echo "APK not found at $APK_OUT" >&2
  exit 1
fi

mkdir -p "$WEB_DIR"
APK_NAME="flowx-connector-${VERSION_NAME}.apk"
cp "$APK_OUT" "$WEB_DIR/$APK_NAME"
cp "$APK_OUT" "$WEB_DIR/flowx-connector-latest.apk"

SIZE_MB="$(python3 -c "import os; print(f'{os.path.getsize(\"$WEB_DIR/$APK_NAME\") / (1024*1024):.1f}')")"
TODAY="$(date '+%b %-d, %Y')"

python3 - "$INDEX_FILE" "$VERSION_NAME" "$SIZE_MB" "$TODAY" "$APK_NAME" <<'PY'
import re, sys
path, ver, size_mb, today, apk_name = sys.argv[1:6]
html = open(path, encoding="utf-8").read()
html = re.sub(r'<span class="badge">[^<]*</span>', f'<span class="badge">v{ver}</span>', html, count=1)
html = re.sub(r'<span class="size">[^<]*</span>', f'<span class="size">Android · {size_mb} MB · Updated {today}</span>', html, count=1)
html = re.sub(r'href="[^"]*\.apk"', f'href="{apk_name}"', html, count=1)
open(path, "w", encoding="utf-8").write(html)
PY

echo "==> Verifying live endpoints..."
curl -fsSI "$DOMAIN_URL/" | head -n 5
curl -fsSI "$DOMAIN_URL/$APK_NAME" | head -n 5
echo "==> Deployed: $DOMAIN_URL/ -> $DOMAIN_URL/$APK_NAME (v$VERSION_NAME, ${SIZE_MB} MB)"
