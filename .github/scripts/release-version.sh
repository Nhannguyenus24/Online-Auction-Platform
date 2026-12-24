#!/usr/bin/env bash
#
# Work out versions, validate tags and write release notes for a component:
# `frontend` or `backend`, which is also the directory its commits touch.
# Git tags are the only source of truth: <component>-v<major>.<minor>.<patch>,
# with an optional -rc.<n> suffix for release candidates.
#
# Usage:
#   release-version.sh <component> next [auto|patch|minor|major] [--rc]
#       Print the next tag for HEAD. `auto` derives the bump from the
#       Conventional Commits that touched <component>/ since the last stable tag.
#   release-version.sh <component> check <tag>
#       Fail unless the tag is well formed.
#   release-version.sh <component> notes <tag> [<rev>]
#       Print markdown release notes for <tag>, built from <rev> (default HEAD).
#
# Only the result goes to stdout; diagnostics go to stderr.
# Kept compatible with bash 3.2 so it also runs on a stock macOS shell.

set -euo pipefail

usage() { sed -n '3,19p' "$0" | sed 's/^# \{0,1\}//' >&2; exit 2; }

case ${1:-} in frontend|backend) COMPONENT=$1; shift ;; *) usage ;; esac
PREFIX="${COMPONENT}-v"
FIRST_VERSION='0.1.0'
NUM='(0|[1-9][0-9]*)'
STABLE_RE="^${PREFIX}${NUM}[.]${NUM}[.]${NUM}$"
TAG_RE="^${PREFIX}${NUM}[.]${NUM}[.]${NUM}(-rc[.][1-9][0-9]*)?$"

cd "$(git rev-parse --show-toplevel)"

die() {
  if [ "${GITHUB_ACTIONS:-}" = 'true' ]; then
    echo "::error title=${COMPONENT} version::$*" >&2
  else
    echo "error: $*" >&2
  fi
  exit 1
}

# Newest tag reachable from <rev> that matches <regex>, ignoring <exclude>.
latest_tag() {
  local rev=$1 regex=$2 exclude=${3:-}
  git -c versionsort.suffix=-rc tag --merged "$rev" --sort=-v:refname --list "${PREFIX}*" \
    | awk -v re="$regex" -v skip="$exclude" '$0 ~ re && $0 != skip && !found { print; found = 1 }'
}

# auto -> patch | minor | major, from the commits that touched the component.
detect_bump() {
  local range=$1 subjects bodies
  subjects=$(git log --no-merges --format=%s "$range" -- "$COMPONENT")
  bodies=$(git log --no-merges --format=%b "$range" -- "$COMPONENT")
  if grep -qE '^[a-z]+(\([^)]*\))?!:' <<< "$subjects" \
     || grep -qE '^BREAKING[ -]CHANGE:' <<< "$bodies"; then
    echo major
  elif grep -qE '^feat(\([^)]*\))?:' <<< "$subjects"; then
    echo minor
  else
    echo patch
  fi
}

cmd_next() {
  local bump=auto rc=false arg
  for arg in "$@"; do
    case $arg in
      auto|patch|minor|major) bump=$arg ;;
      --rc) rc=true ;;
      *) die "unknown argument '$arg'" ;;
    esac
  done

  local last version major minor patch
  last=$(latest_tag HEAD "$STABLE_RE")

  if [ -z "$last" ] && [ "$bump" = auto ]; then
    echo "No stable ${PREFIX}* tag yet, starting at ${FIRST_VERSION}" >&2
    version=$FIRST_VERSION
  else
    IFS=. read -r major minor patch <<< "${last#"$PREFIX"}"
    major=${major:-0}; minor=${minor:-0}; patch=${patch:-0}

    if [ "$bump" = auto ]; then
      if git diff --quiet "$last" HEAD -- "$COMPONENT"; then
        die "${COMPONENT}/ has not changed since ${last}; pick patch, minor or major to release anyway"
      fi
      bump=$(detect_bump "${last}..HEAD")
      # Before 1.0.0 a breaking change only moves the minor version. Going to
      # 1.0.0 is a decision for a person: pass `major` explicitly.
      if [ "$bump" = major ] && [ "$major" -eq 0 ]; then bump=minor; fi
    fi

    case $bump in
      major) major=$((major + 1)); minor=0; patch=0 ;;
      minor) minor=$((minor + 1)); patch=0 ;;
      patch) patch=$((patch + 1)) ;;
    esac
    version="${major}.${minor}.${patch}"
    echo "Last stable tag: ${last:-none}, bump: ${bump}" >&2
  fi

  local tag="${PREFIX}${version}"
  if [ "$rc" = true ]; then
    local n
    n=$(git tag --list "${tag}-rc.*" | sed "s/^.*-rc\.//" | grep -E '^[0-9]+$' | sort -n | tail -n 1 || true)
    tag="${tag}-rc.$(( ${n:-0} + 1 ))"
  fi

  if git rev-parse --quiet --verify "refs/tags/${tag}" >/dev/null; then
    die "tag ${tag} already exists on another commit"
  fi
  echo "$tag"
}

cmd_check() {
  local tag=${1:?usage: release-version.sh <component> check <tag>}
  [[ $tag =~ $TAG_RE ]] \
    || die "'${tag}' is not a valid ${COMPONENT} tag, expected ${PREFIX}1.2.3 or ${PREFIX}1.2.3-rc.1"
  echo "${tag} is well formed" >&2
}

cmd_notes() {
  local tag=${1:?usage: release-version.sh <component> notes <tag> [<rev>]} rev=${2:-HEAD}
  local previous range log
  # A stable release lists everything since the previous stable release; a
  # release candidate only lists what is new since the previous tag.
  if [[ $tag =~ $STABLE_RE ]]; then
    previous=$(latest_tag "$rev" "$STABLE_RE" "$tag")
  else
    previous=$(latest_tag "$rev" "$TAG_RE" "$tag")
  fi
  range=${previous:+${previous}..}${rev}
  log=$(git log --no-merges --format='%s (%h)' "$range" -- "$COMPONENT")

  if [ -n "$previous" ]; then echo "Changes since \`${previous}\`:"; else echo "First tagged ${COMPONENT} release."; fi
  echo

  section() {
    local title=$1 lines=$2
    [ -z "$lines" ] && return 0
    printf '### %s\n\n' "$title"
    sed 's/^/- /' <<< "$lines"
    echo
  }
  section 'Features' "$(grep -E '^feat[(:!]' <<< "$log" || true)"
  section 'Fixes'    "$(grep -E '^fix[(:!]' <<< "$log" || true)"
  section 'Other'    "$(grep -vE '^(feat|fix)[(:!]' <<< "$log" || true)"
}

command=${1:-}
[ $# -gt 0 ] && shift
case $command in
  next)  cmd_next "$@" ;;
  check) cmd_check "$@" ;;
  notes) cmd_notes "$@" ;;
  *) usage ;;
esac
