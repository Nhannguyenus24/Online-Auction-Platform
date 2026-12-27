#!/usr/bin/env bash
#
# Print the commit that the current change is based on, so that base..HEAD is
# exactly what a push or pull request adds. Needs a full clone (fetch-depth: 0).
#
# Environment: EVENT_NAME, DEFAULT_BRANCH, BASE_REF (pull requests), BEFORE (pushes)

set -euo pipefail

: "${EVENT_NAME:?}" "${DEFAULT_BRANCH:?}"
base_ref=${BASE_REF:-$DEFAULT_BRANCH}
before=${BEFORE:-}

if [ "$EVENT_NAME" = push ] && [ -n "$before" ] && git cat-file -e "${before}^{commit}" 2>/dev/null; then
  echo "$before"
  exit 0
fi

# Pull request, manual run, new branch, or a force push whose old tip is gone
base=$(git merge-base "origin/${base_ref}" HEAD)
if [ "$base" = "$(git rev-parse HEAD)" ]; then
  # Nothing on top of the base branch, e.g. a manual run on main: look at the tip
  base=$(git rev-parse HEAD~1)
fi
echo "$base"
