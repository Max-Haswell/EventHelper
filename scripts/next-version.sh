#!/usr/bin/env bash
# Вычисляет следующую свободную версию мода для ветки 1.7.10.
# Продолжает нумерацию оригинального проекта: 1.13.1 -> 1.13.2 -> 1.13.3 ...
# Печатает две строки: VERSION=<версия> и PREV_TAG=<последний релизный тег>
set -euo pipefail

CURRENT="$(grep -E '^modVersion=' gradle.properties | cut -d= -f2 | tr -d '[:space:]')"
if [ -z "$CURRENT" ]; then
	echo "modVersion не найден в gradle.properties" >&2
	exit 1
fi

TAGS="$(git tag --list '1.7.10-*' --sort=-v:refname || true)"
PREV_TAG="$(printf '%s\n' "$TAGS" | head -n1)"

MAJOR="${CURRENT%.*}"
PATCH="${CURRENT##*.}"
CANDIDATE="$CURRENT"

while printf '%s\n' "$TAGS" | grep -qx "1.7.10-${CANDIDATE}"; do
	PATCH=$((PATCH + 1))
	CANDIDATE="${MAJOR}.${PATCH}"
done

echo "VERSION=${CANDIDATE}"
echo "PREV_TAG=${PREV_TAG}"
