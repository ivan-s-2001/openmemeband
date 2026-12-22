#!/usr/bin/env bash
# Retry network throttling/outages, not failed tests, lint, or compilation.
set -euo pipefail
work=$(mktemp -d)
log="$work/gradle.log"
trap 'rm -rf "$work"' EXIT

# Same pinned lint version and glob rules as build.gradle.kts. The official,
# self-contained release avoids resolving ktlint's full Maven dependency tree
# on every cold CI runner. Its checksum is verified before execution.
gradle_args=()
lint=false
for arg in "$@"; do
  if [[ "$arg" == ktlintCheck || "$arg" == :ktlintCheck ]]; then
    lint=true
  else
    gradle_args+=("$arg")
  fi
done
if [[ "$lint" == true ]]; then
  ktlint="$work/ktlint"
  curl -fsSL --retry 3 --retry-all-errors --connect-timeout 15 --max-time 180 \
    https://github.com/ktlint/ktlint/releases/download/1.8.0/ktlint -o "$ktlint"
  echo "a3fd620207d5c40da6ca789b95e7f823c54e854b7fade7f613e91096a3706d75  $ktlint" | sha256sum -c -
  java -jar "$ktlint" '**/src/**/*.kt' '**/*.gradle.kts' '!**/build/**'
  python3 scripts/test_russian_resources.py
fi
if (( ${#gradle_args[@]} == 0 )); then exit 0; fi
for attempt in 1 2 3; do
  if ./gradlew "${gradle_args[@]}" 2>&1 | tee "$log"; then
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
