#!/usr/bin/env bash
# Ship v2pher for iPhone to TestFlight — one command.
#
#   ./release.sh              next patch, then upload
#   ./release.sh current      ship MARKETING_VERSION as it is now
#   ./release.sh minor|major  bump, then upload
#   ./release.sh 0.2.0        exact version, then upload
#
# It writes the notes if missing, sets the version, commits, tags ios-vX.Y.Z,
# and pushes. GitHub Actions builds, signs and sends the build to TestFlight.
#
# You only need to be logged in to GitHub so push works:
#   gh auth login
#   # or: git credential / SSH key for origin
#
# Options:
#   --dry-run   print the plan; change nothing
#   --no-push   commit and tag locally; do not push
set -euo pipefail

cd "$(dirname "$0")"
repo_root="$(cd .. && pwd)"
cd "$repo_root"

dry_run=0
do_push=1
bump="patch"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --dry-run) dry_run=1; shift ;;
    --no-push) do_push=0; shift ;;
    -h|--help)
      sed -n '2,20p' "$0" | sed 's/^# \{0,1\}//'
      exit 0
      ;;
    -*)
      echo "Unknown option: $1" >&2
      exit 1
      ;;
    *)
      bump="$1"
      shift
      ;;
  esac
done

die() { echo "error: $*" >&2; exit 1; }
info() { echo "$*"; }

current="$(sed -n 's/^[[:space:]]*MARKETING_VERSION:[[:space:]]*"\([^"]*\)".*/\1/p' ios/project.yml | head -1)"
[[ -n "$current" ]] || die "MARKETING_VERSION not found in ios/project.yml"
[[ "$current" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || die "MARKETING_VERSION is not x.y.z: $current"

IFS=. read -r major minor patch <<<"$current"
case "$bump" in
  patch) version="$major.$minor.$((patch + 1))" ;;
  minor) version="$major.$((minor + 1)).0" ;;
  major) version="$((major + 1)).0.0" ;;
  current) version="$current" ;;
  *)
    [[ "$bump" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || die "version must be x.y.z, patch, minor, major or current (got: $bump)"
    version="$bump"
    ;;
esac

tag="ios-v$version"
notes="ios/release-notes/$tag.md"
branch="$(git rev-parse --abbrev-ref HEAD)"
prev_tag="$(git tag -l 'ios-v*' | sort -V | tail -1 || true)"

info "Current version: $current"
info "Release version: $version"
info "Tag:             $tag"
info "Notes:           $notes"
info "Branch:          $branch"

[[ "$branch" == "main" ]] || die "checkout main first (on $branch)"

write_notes_if_missing() {
  [[ -f "$notes" ]] && return 0
  mkdir -p ios/release-notes
  {
    echo "# v2pher for iPhone $version"
    echo
    if [[ -n "$prev_tag" ]]; then
      git log "${prev_tag}..HEAD" --pretty=format:'- %s' -- ios/ || true
    fi
  } > "$notes"
  # Ensure at least one bullet so CI / TestFlight always have notes.
  if ! grep -q '^- ' "$notes"; then
    cat > "$notes" <<EOF
# v2pher for iPhone $version

- Build $version for TestFlight
EOF
  fi
  info "Wrote $notes"
}

if [[ "$dry_run" -eq 1 ]]; then
  if [[ -f "$notes" ]]; then
    info "Notes: already present"
  else
    info "Notes: would create from commits since ${prev_tag:-start}"
  fi
  info "Dry run only. Would set version, commit, tag $tag, and push to origin."
  exit 0
fi

# If this version was already tagged locally and only push is missing, just push.
if git rev-parse "$tag" >/dev/null 2>&1; then
  if git ls-remote --exit-code --tags origin "refs/tags/$tag" >/dev/null 2>&1; then
    die "tag $tag already exists on origin — pick a newer version"
  fi
  info "Tag $tag already exists locally; pushing it to origin…"
  if [[ "$do_push" -eq 1 ]]; then
    git push origin main
    git push origin "$tag"
    info
    info "Pushed $tag. Actions will build, sign and send it to TestFlight."
    info "Watch: https://github.com/edwin3arki3/v2phxr/actions/workflows/ios.yml"
  else
    info "Tagged locally. Push when ready: git push origin main && git push origin $tag"
  fi
  exit 0
fi

git ls-remote --exit-code --tags origin "refs/tags/$tag" >/dev/null 2>&1 \
  && die "tag $tag already exists on origin"

# Refuse unrelated dirty files; allow only release files this script owns.
allowed_dirty='^(ios/project\.yml|ios/release\.sh|ios/README\.md|ios/release-notes/|\.github/workflows/ios\.yml)'
while IFS= read -r line; do
  [[ -z "$line" ]] && continue
  path="${line:3}"
  path="${path#"${path%%[![:space:]]*}"}"
  # git status --porcelain rename: "R  old -> new"
  if [[ "$path" == *" -> "* ]]; then
    path="${path##* -> }"
  fi
  if [[ ! "$path" =~ $allowed_dirty ]]; then
    die "working tree has unrelated changes ($path); commit or stash first"
  fi
done < <(git status --porcelain)

write_notes_if_missing

if [[ "$version" != "$current" ]]; then
  tmp="$(mktemp)"
  sed "s/^\\([[:space:]]*MARKETING_VERSION:[[:space:]]*\\)\"[^\"]*\"/\\1\"$version\"/" ios/project.yml > "$tmp"
  mv "$tmp" ios/project.yml
  grep -q "MARKETING_VERSION: \"$version\"" ios/project.yml || die "failed to set MARKETING_VERSION"
fi

# Stage everything that belongs to this ship (version, notes, helper, CI/README).
git add \
  ios/project.yml \
  ios/release-notes/"$tag.md" \
  ios/release.sh \
  ios/README.md \
  .github/workflows/ios.yml \
  2>/dev/null || true

if [[ -n "$(git diff --cached --name-only)" ]]; then
  git commit -m "$(cat <<EOF
iPhone $version: send to TestFlight

EOF
)"
fi

git tag -a "$tag" -m "v2pher for iPhone $version"
info "Created tag $tag"

if [[ "$do_push" -ne 1 ]]; then
  info "Tagged locally. Push when ready:"
  info "  git push origin main && git push origin $tag"
  exit 0
fi

info "Pushing main and $tag…"
if ! git push origin main; then
  die "push to origin failed. Log in, then run: ./ios/release.sh current
  gh auth login
  # or fix SSH / HTTPS credentials for git@github.com:edwin3arki3/v2phxr.git"
fi

if ! git push origin "$tag"; then
  die "tag push failed. After login run: git push origin $tag"
fi

info
info "Done. Actions is building and will upload to TestFlight."
info "Watch: https://github.com/edwin3arki3/v2phxr/actions/workflows/ios.yml"
info "On iPhone: open TestFlight after Apple finishes processing (≈10–30 min)."
