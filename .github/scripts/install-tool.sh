#!/usr/bin/env bash
#
# Download a release binary, verify its checksum and put it on the PATH.
# To upgrade a tool, change its version and checksum here.
#
# Usage: install-tool.sh actionlint|zizmor|gitleaks|trivy

set -euo pipefail

case ${1:?usage: install-tool.sh <tool>} in
  actionlint)
    url=https://github.com/rhysd/actionlint/releases/download/v1.7.12/actionlint_1.7.12_linux_amd64.tar.gz
    sha256=8aca8db96f1b94770f1b0d72b6dddcb1ebb8123cb3712530b08cc387b349a3d8 ;;
  zizmor)
    url=https://github.com/zizmorcore/zizmor/releases/download/v1.33.1/zizmor-x86_64-unknown-linux-gnu.tar.gz
    sha256=3e6a301c7a820a2501915f5a9de8c0486da82bdec7965f068477538a98743d43 ;;
  gitleaks)
    url=https://github.com/gitleaks/gitleaks/releases/download/v8.30.1/gitleaks_8.30.1_linux_x64.tar.gz
    sha256=551f6fc83ea457d62a0d98237cbad105af8d557003051f41f3e7ca7b3f2470eb ;;
  trivy)
    url=https://github.com/aquasecurity/trivy/releases/download/v0.77.0/trivy_0.77.0_Linux-64bit.tar.gz
    sha256=c9504e6ff8184b91e8e7266c84ad8538f76347f1e5488e07cb083855883cd9a6 ;;
  *) echo "unknown tool: $1" >&2; exit 2 ;;
esac

bin=${RUNNER_TEMP:-/tmp}/bin
archive=$(mktemp)
mkdir -p "$bin"
curl -fsSL --retry 3 -o "$archive" "$url"
echo "${sha256}  ${archive}" | sha256sum --check --quiet
tar -xzf "$archive" -C "$bin"
rm "$archive"
[ -x "$bin/$1" ]
if [ -n "${GITHUB_PATH:-}" ]; then echo "$bin" >> "$GITHUB_PATH"; fi
