#!/usr/bin/env bash
# Генерация описания релиза на русском языке.
# Использование: scripts/release-notes.sh <версия> [предыдущий-тег]
set -euo pipefail

VERSION="${1:?не указана версия}"
PREV_TAG="${2:-}"

MC_VERSION="$(grep -E '^mcVersion=' gradle.properties | cut -d= -f2)"
REPO="${GITHUB_REPOSITORY:-Max-Haswell/EventHelper}"
COMMIT_URL="https://github.com/${REPO}/commit"

if [ -n "$PREV_TAG" ]; then
	CHANGES="$(git log --no-merges --pretty=format:"- %s ([%h](${COMMIT_URL}/%H))" "${PREV_TAG}..HEAD" \
		| grep -v -E '^- ci: версия |\[skip ci\]' || true)"
	RANGE_TEXT="Изменения относительно \`${PREV_TAG}\`."
else
	CHANGES="$(git log --no-merges -n 30 --pretty=format:"- %s ([%h](${COMMIT_URL}/%H))" HEAD \
		| grep -v -E '^- ci: версия |\[skip ci\]' || true)"
	RANGE_TEXT="Предыдущий релизный тег не найден, показаны последние коммиты ветки."
fi

if [ -z "$CHANGES" ]; then
	CHANGES="- Технические правки сборки и инфраструктуры, поведение мода не изменилось."
fi

cat <<EOF
**Это полный релиз (не предрелиз и не тестовая сборка) для версии Minecraft ${MC_VERSION}.**
Мод серверный: устанавливается только на сервер, клиенту он не требуется.
Предназначен для Forge ${MC_VERSION} и гибридных ядер (Cauldron / Thermos / Crucible / HaswellCore).

### Внесённые изменения

${RANGE_TEXT}

${CHANGES}

### Установка

1. Скачайте \`EventHelper-v${VERSION}.jar\` из раздела **Assets** ниже.
2. Положите файл в папку \`mods\` сервера.
3. Убедитесь, что на сервере установлены плагины приватов (по умолчанию EventHelper отправляет события в WorldGuard и LWC).
4. Перезапустите сервер. Конфигурация создаётся в \`config/Events/\`.
5. На клиент этот мод ставить не нужно.
EOF
