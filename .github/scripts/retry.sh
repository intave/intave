#!/usr/bin/env bash
#
# Copyright 2026 Intave
#
# This software is licensed under the PolyForm Perimeter License 1.0.0.
# You may use this software for any purpose, except for providing to
# others any product that competes with the software.
#
# A copy of the license is available at:
#   https://polyformproject.org/licenses/perimeter/1.0.0/
#

set -euo pipefail

delays=(30 60 120)
attempts=$(( ${#delays[@]} + 1 ))
log=$(mktemp)
trap 'rm -f "$log"' EXIT

for ((attempt = 1; attempt <= attempts; attempt++)); do
  set +e
  "$@" 2>&1 | tee "$log"
  status=${PIPESTATUS[0]}
  set -e

  if (( status == 0 )); then
    exit 0
  fi
  if (( attempt == attempts || status == 130 || status == 143 )) || grep -qE 'Compilation failed; see the compiler|There were failing tests\.|Shutting down server due to test failure' "$log"; then
    exit "$status"
  fi

  delay=$(( delays[attempt - 1] + RANDOM % 31 ))
  echo "::warning::Command failed (attempt ${attempt}/${attempts}, exit ${status}). Retrying in ${delay}s."
  sleep "$delay"
done
