#!/usr/bin/env bash
# Run Gradle and, on failure, re-emit the lines that say what broke as
# ::error:: annotations and into the step summary.
#
#   tools/ci_gradle.sh testProdDebugUnitTest
#   tools/ci_gradle.sh :app:koverXmlReportProdDebug
#
# The raw job log is served from a storage host that is not reachable from
# every environment, so a red step that says only "exit code 1" sends you
# digging for a compiler message that is right there in the output.
set -uo pipefail
cd "$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

log="$(mktemp)"
./gradlew "$@" 2>&1 | tee "$log"
status=$?
if [[ $status -eq 0 ]]; then
  exit 0
fi

FILTER='^e: |^FAILURE:|What went wrong| FAILED$|error: |Exception|AssertionError|Could not resolve|Unresolved|not found|No tests'
{
  echo "## Gradle failure: \`$*\`"
  echo '```'
  grep -E "$FILTER" "$log" | head -60
  echo '```'
} >> "${GITHUB_STEP_SUMMARY:-/dev/null}"
if grep -qE "$FILTER" "$log"; then
  grep -E "$FILTER" "$log" | head -30 | cut -c1-400 \
    | sed 's/^/::error::[gradle] /' || true
else
  # Nothing matched: annotate the tail anyway, so a red step is never
  # anonymous just because the failure wore an unexpected hat.
  tail -30 "$log" | cut -c1-400 | sed 's/^/::error::[gradle] /' || true
fi
exit "$status"
