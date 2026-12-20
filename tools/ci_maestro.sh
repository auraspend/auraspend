#!/usr/bin/env bash
# Run the Maestro suite under the same annotation capture as tools/ci_gradle.sh:
# a red suite must say *which* flow broke in the annotations, because the raw
# job log is served from a storage host that is not reachable from every
# environment.
#
#   tools/ci_maestro.sh            # whole suite (delegates to run_maestro.sh)
#   tools/ci_maestro.sh 01 02      # only flows 01*, 02*
set -uo pipefail
cd "$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

log="$(mktemp)"
./tools/run_maestro.sh "$@" 2>&1 | tee "$log"
status=$?
if [[ $status -eq 0 ]]; then
  exit 0
fi

FILTER='FAILED|Invalid flow|Assertion|Exception|ONBOARDING|SUITE|not connected|Device server|java\.lang|Maestro driver'
{
  echo "## Maestro suite failure"
  echo '```'
  grep -E "$FILTER" "$log" | head -60
  echo '```'
} >> "${GITHUB_STEP_SUMMARY:-/dev/null}"
grep -E "$FILTER" "$log" | head -30 | cut -c1-400 \
  | sed 's/^/::error::[maestro] /' || true
exit "$status"
