#!/usr/bin/env bash
# Keep useful build failures visible in PR annotations even without the full job log.
set -euo pipefail
log=$(mktemp)
trap 'rm -f "$log"' EXIT
./gradlew --console=plain --max-workers=3 "$@" 2>&1 | tee "$log" || {
    result=${PIPESTATUS[0]}
    grep -E '^([*>] |e: | +>|[[:space:]]*Could not |FAILURE:|[[:space:]]*error:|Exception in thread)' "$log" |
        grep -v '^> Task ' | tail -14 | cut -c1-350 |
        while IFS= read -r line; do
            printf '::error title=Gradle::%s\n' "${line//%/%25}"
        done || true
    exit "$result"
}
