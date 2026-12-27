#!/usr/bin/env bash
set -euo pipefail

FALLBACK="${1:?usage: resolve_version.sh <X.Y.Z>}"
if [[ ! "$FALLBACK" =~ ^v?([0-9]+\.[0-9]+)(\.[0-9]+)?$ ]]; then
  echo "Invalid fallback version: $FALLBACK" >&2
  exit 1
fi
MAJOR_MINOR="${BASH_REMATCH[1]}"
CLEAN_FALLBACK="${FALLBACK#v}"
if [[ ! "$CLEAN_FALLBACK" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
  CLEAN_FALLBACK="${MAJOR_MINOR}.0"
fi

if ! git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  printf '%s\n' "$CLEAN_FALLBACK"
  exit 0
fi

if [ "$(git rev-parse --is-shallow-repository 2>/dev/null || echo true)" = "true" ]; then
  printf '%s\n' "$CLEAN_FALLBACK"
  exit 0
fi

BASE_TAG="v${MAJOR_MINOR}.0"
if git rev-parse --verify --quiet "refs/tags/${BASE_TAG}" >/dev/null 2>&1; then
  PATCH="$(git rev-list --count "refs/tags/${BASE_TAG}..HEAD")"
else
  PATCH="$(git rev-list --count HEAD)"
fi

if [[ ! "$PATCH" =~ ^[0-9]+$ ]]; then
  echo "Invalid commit count: $PATCH" >&2
  exit 1
fi

printf '%s.%s\n' "$MAJOR_MINOR" "$PATCH"
