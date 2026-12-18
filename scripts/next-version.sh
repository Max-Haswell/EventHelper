#!/usr/bin/env bash
# Вычисляет следующую свободную версию мода.
# Новые релизные теги имеют формат v<версия>; старые 1.7.10-<версия>
# распознаются на переходный период.
# Печатает VERSION=<версия> и PREV_TAG=<последний релизный тег>.
set -euo pipefail

CURRENT="$(grep -E '^modVersion=' gradle.properties | cut -d= -f2 | tr -d '[:space:]')"
if [ -z "$CURRENT" ]; then
	echo "modVersion не найден в gradle.properties" >&2
	exit 1
fi

VERSION_TAGS="$(git tag --list 'v[0-9]*' | grep -E '^v[0-9]+(\.[0-9]+){1,2}$' | sed 's/^v//' || true)"
LEGACY_TAGS="$(git tag --list '1.7.10-*' | sed -nE 's/^1\.7\.10-([0-9]+(\.[0-9]+){1,2})$/\1/p' || true)"
ALL_VERSIONS="$(printf '%s\n%s\n' "$VERSION_TAGS" "$LEGACY_TAGS" | sed '/^$/d' | sort -Vu)"
PREV_VERSION="$(printf '%s\n' "$ALL_VERSIONS" | sort -V | tail -n1)"
PREV_TAG=""
if [ -n "$PREV_VERSION" ]; then
	if git rev-parse -q --verify "refs/tags/v${PREV_VERSION}" >/dev/null; then
		PREV_TAG="v${PREV_VERSION}"
	else
		PREV_TAG="1.7.10-${PREV_VERSION}"
	fi
fi

MAJOR="${CURRENT%.*}"
PATCH="${CURRENT##*.}"
CANDIDATE="$CURRENT"
while git rev-parse -q --verify "refs/tags/v${CANDIDATE}" >/dev/null || git rev-parse -q --verify "refs/tags/1.7.10-${CANDIDATE}" >/dev/null; do
	PATCH=$((PATCH + 1))
	CANDIDATE="${MAJOR}.${PATCH}"
done

echo "VERSION=${CANDIDATE}"
echo "PREV_TAG=${PREV_TAG}"
