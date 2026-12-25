#!/usr/bin/env bash
#
# Exercise release-version.sh against a throwaway repository.
# Usage: .github/scripts/test-release-version.sh
set -euo pipefail

script="$(cd "$(dirname "$0")" && pwd)/release-version.sh"
repo=$(mktemp -d)
trap 'rm -rf "$repo"' EXIT
cd "$repo"
# Do not let the CI environment change the output format.
unset GITHUB_ACTIONS

git init -q -b main
git config user.name test
git config user.email test@example.com
git config commit.gpgsign false
git config tag.gpgsign false
git config core.hooksPath /dev/null
mkdir frontend backend

failures=0
commit() { # <dir> <message> [<body>]
  echo "$RANDOM$RANDOM" >> "$1/file"
  git add -A
  git commit -q -m "$2" ${3:+-m "$3"}
}
expect() { # <expected> <args...>
  local want=$1 got component=${COMPONENT:-frontend}; shift
  got=$("$script" "$component" "$@" 2>/dev/null) || got='<error>'
  if [ "$got" = "$want" ]; then
    echo "ok   $* -> $got"
  else
    echo "FAIL $* -> $got (wanted $want)"; failures=$((failures + 1))
  fi
}

commit frontend 'feat(frontend): add app'
expect frontend-v0.1.0 next
expect frontend-v0.1.0-rc.1 next auto --rc
expect frontend-v1.0.0 next major

git tag frontend-v0.1.0
expect '<error>' next
expect frontend-v0.1.1 next patch

commit backend 'feat(gateway): add endpoint'
expect '<error>' next

commit frontend 'fix(ui): align button'
expect frontend-v0.1.1 next
commit frontend 'feat(product): show badge'
expect frontend-v0.2.0 next
commit frontend 'feat(auth)!: drop old login'
expect frontend-v0.2.0 next

git tag frontend-v0.2.0-rc.1
git tag frontend-v0.2.0-rc.2
expect frontend-v0.2.0-rc.3 next auto --rc
expect frontend-v0.2.0 next

git tag frontend-v1.9.0
commit frontend 'fix(ui): tweak' 'BREAKING CHANGE: new url scheme'
expect frontend-v2.0.0 next
git tag frontend-v1.10.0
commit frontend 'fix(ui): tweak again'
expect frontend-v1.10.1 next

expect '' check frontend-v1.2.3
expect '' check frontend-v1.2.3-rc.4
for bad in v1.2.3 frontend-v1.2 frontend-v01.2.3 frontend-v1.2.3-beta 'frontend-v1.2.3;id'; do
  expect '<error>' check "$bad"
done

notes=$("$script" frontend notes frontend-v1.10.1)
if grep -q 'since `frontend-v1.10.0`' <<< "$notes" && grep -q 'tweak again' <<< "$notes" \
   && ! grep -q 'show badge' <<< "$notes"; then
  echo 'ok   notes'
else
  echo "FAIL notes:"; echo "$notes"; failures=$((failures + 1))
fi

# The backend has its own versions, whatever the frontend did
COMPONENT=backend
expect backend-v0.1.0 next
git tag backend-v0.1.0
expect '<error>' next
expect '<error>' check frontend-v1.2.3
COMPONENT=other
expect '<error>' next

[ "$failures" -eq 0 ] || { echo "${failures} failure(s)"; exit 1; }
echo 'all passed'
