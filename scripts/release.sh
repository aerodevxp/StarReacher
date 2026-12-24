#!/usr/bin/env bash
# Cuts a release: bumps versionName/versionCode in app/build.gradle.kts, runs the unit tests,
# commits, tags vX.Y.Z and pushes to GitHub. Pushing the v* tag triggers
# .github/workflows/release.yml, which builds the APK and publishes the GitHub release that the
# in-app updater (Settings → Updates) picks up.
#
# Usage:
#   scripts/release.sh              # bump minor from the current versionName (0.2.0 -> 0.3.0)
#   scripts/release.sh 0.3.1        # explicit version
#   scripts/release.sh 0.4.0-alpha  # pre-release (published as a GitHub pre-release)
#   scripts/release.sh --dry-run    # show what would happen, change nothing
#   scripts/release.sh --skip-tests
set -euo pipefail
cd "$(dirname "$0")/.."

DRY_RUN=0
SKIP_TESTS=0
VERSION=""
for arg in "$@"; do
  case "$arg" in
    --dry-run) DRY_RUN=1 ;;
    --skip-tests) SKIP_TESTS=1 ;;
    -h|--help) sed -n '2,14p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    -*) echo "Unknown option: $arg" >&2; exit 1 ;;
    *) VERSION="$arg" ;;
  esac
done

GRADLE=app/build.gradle.kts
CODE=$(sed -n 's/.*versionCode = \([0-9][0-9]*\).*/\1/p' "$GRADLE" | head -1)
NAME=$(sed -n 's/.*versionName = "\([^"]*\)".*/\1/p' "$GRADLE" | head -1)

if [ -z "$CODE" ] || [ -z "$NAME" ]; then
  echo "Could not read versionCode/versionName from $GRADLE" >&2
  exit 1
fi

if [ -z "$VERSION" ]; then
  VERSION=$(python3 - "$NAME" <<'PY'
import sys
core = sys.argv[1].split('-')[0].split('.')
while len(core) < 3:
    core.append('0')
core[1] = str(int(core[1]) + 1)
core[2] = '0'
print('.'.join(core))
PY
  )
fi

if ! [[ "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.]+)?$ ]]; then
  echo "Version must look like 1.2.3 or 1.2.3-alpha, got: $VERSION" >&2
  exit 1
fi

NEXT_CODE=$((CODE + 1))
TAG="v$VERSION"

if git show-ref --verify --quiet "refs/tags/$TAG"; then
  echo "Tag $TAG already exists locally" >&2
  exit 1
fi
if git ls-remote --exit-code --tags origin "$TAG" >/dev/null 2>&1; then
  echo "Tag $TAG already exists on origin" >&2
  exit 1
fi

echo "Current: $NAME (code $CODE)"
echo "Release: $VERSION (code $NEXT_CODE), tag $TAG"

if [ "$DRY_RUN" -eq 1 ]; then
  echo "--dry-run: would edit $GRADLE, run tests, commit, tag and push. Nothing changed."
  git status --short | sed 's/^/  /'
  exit 0
fi

if [ -n "$(git status --porcelain)" ]; then
  echo "Note: uncommitted changes are included in the release commit:"
  git status --short | sed 's/^/  /'
fi

if [ "$SKIP_TESTS" -eq 0 ]; then
  JAVA_HOME=${JAVA_HOME:-/var/home/raph/opt/jdk21} ./gradlew :app:testDebugUnitTest
fi

python3 - "$GRADLE" "$VERSION" "$NEXT_CODE" <<'PY'
import re, sys
path, version, code = sys.argv[1], sys.argv[2], sys.argv[3]
s = open(path).read()
s = re.sub(r'versionCode = \d+', 'versionCode = ' + code, s, count=1)
s = re.sub(r'versionName = "[^"]+"', 'versionName = "' + version + '"', s, count=1)
open(path, 'w').write(s)
PY

git add -A
git commit -m "Release $TAG"
git tag -a "$TAG" -m "Star Reacher $TAG"
git push origin HEAD
git push origin "$TAG"

echo
echo "Pushed $TAG. GitHub Actions is building and attaching the APK:"
echo "  https://github.com/aerodevxp/StarReacher/actions"
echo "Once the release is published it shows up in Settings -> Updates."
