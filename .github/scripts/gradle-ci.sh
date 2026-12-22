#!/usr/bin/env bash
# Retry network throttling/outages, not failed tests, lint, or compilation.
set -euo pipefail
log=$(mktemp)
trap 'rm -f "$log"' EXIT
for attempt in 1 2 3; do
  if ./gradlew "$@" 2>&1 | tee "$log"; then
    exit 0
  else
    statuses=("${PIPESTATUS[@]}")
    status=${statuses[0]}
    if (( status == 0 )); then status=${statuses[1]}; fi
  fi
  if (( attempt == 3 )) || ! grep -Eq 'Received status code (429|502|503|504) from server' "$log"; then
    exit "$status"
  fi
  delay=$((attempt * 15))
  echo "Temporary dependency-server failure; retrying Gradle in ${delay}s ($attempt/3)."
  sleep "$delay"
done
