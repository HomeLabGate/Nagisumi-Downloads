#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Copyright (C) 2026 Pourya FA
# Fails when tracked files, or extra files passed as arguments, contain private details.
# Local extended regexes live in the gitignored .private-patterns file, one per line.
# Usage: scripts/check-private.sh [extra-file ...]
set -euo pipefail
cd "$(dirname "$0")/.."

pat="${PRIVATE_PATTERNS:-.private-patterns}"
list=$(mktemp)
trap 'rm -f "$list"' EXIT

printf '%s\n' \
  'nvapi-[A-Za-z0-9_-]{20,}' \
  'sk-[A-Za-z0-9]{20,}' \
  'ghp_[A-Za-z0-9]{30,}' \
  'gho_[A-Za-z0-9]{30,}' \
  'AKIA[0-9A-Z]{16}' \
  '-----BEGIN [A-Z ]*PRIVATE KEY-----' > "$list"

if [[ -s "$pat" ]]; then
  grep -vE '^\s*(#|$)' "$pat" >> "$list" || true
else
  printf '%s\n' \
    "check-private: no pattern file ($pat); only built-in rules run." \
    'Create it locally to check additional private details.' >&2
fi

found=0
if git grep -nIiE -f "$list" -- . ':!.private-patterns'; then
  found=1
fi
for file in "$@"; do
  if grep -nHIiE -f "$list" "$file"; then
    found=1
  fi
done

if (( found )); then
  printf '%s\n' \
    'check-private: private details found above.' \
    'Remove or genericize them before pushing.' >&2
  exit 1
fi
printf '%s\n' 'check-private: clean.'
