#!/usr/bin/env bash
# Генерация описания релиза на русском языке.
# Использование: scripts/release-notes.sh <версия> <файл-jar> [предыдущий-тег]
set -euo pipefail

VERSION="${1:?не указана версия}"
JAR_FILE="${2:?не указан файл jar}"
PREV_TAG="${3:-}"

MC_VERSION="$(grep -E '^mcVersion=' gradle.properties | cut -d= -f2)"
FORGE_VERSION="$(grep -E '^forgeVersion=' gradle.properties | cut -d= -f2)"
TAG="1.7.10-${VERSION}"
REPO="${GITHUB_REPOSITORY:-Max-Haswell/EventHelper}"
SHA_SHORT="$(git rev-parse --short HEAD)"

if [ -n "$PREV_TAG" ]; then
	CHANGES="$(git log --no-merges --pretty=format:'- %s (`%h`)' "${PREV_TAG}..HEAD" \
		| grep -v -E '^- ci: версия |\[skip ci\]' || true)"
	RANGE_TEXT="Изменения относительно \`${PREV_TAG}\`."
else
	CHANGES="$(git log --no-merges -n 30 --pretty=format:'- %s (`%h`)' HEAD \
		| grep -v -E '^- ci: версия |\[skip ci\]' || true)"
	RANGE_TEXT="Предыдущий релизный тег не найден, показаны последние коммиты ветки."
fi

if [ -z "$CHANGES" ]; then
	CHANGES="- Технические правки сборки и инфраструктуры, поведение мода не изменилось."
fi

if [ -f "$JAR_FILE" ]; then
	SHA256="$(sha256sum "$JAR_FILE" | cut -d' ' -f1)"
	SIZE="$(du -h "$JAR_FILE" | cut -f1)"
else
	SHA256="(файл недоступен на этапе генерации описания)"
	SIZE="-"
fi

cat <<EOF
## EventHelper ${VERSION} — полный релиз для Minecraft ${MC_VERSION}

**Это полный релиз (не предрелиз и не тестовая сборка) для версии Minecraft ${MC_VERSION}.**
Мод серверный: устанавливается только на сервер, клиенту он не требуется.
Предназначен для Forge ${MC_VERSION} и гибридных ядер (Cauldron / Thermos / Crucible / HaswellCore).

### Параметры сборки

| Параметр | Значение |
| --- | --- |
| Minecraft | ${MC_VERSION} |
| Forge | ${FORGE_VERSION} |
| Версия мода | ${VERSION} (внутренняя \`${MC_VERSION}-${VERSION}\`) |
| Java | 8 |
| Основной файл | \`${JAR_FILE##*/}\` (${SIZE}) |
| Ветка | \`1.7.10\` |
| Коммит | \`${SHA_SHORT}\` |
| Тег | \`${TAG}\` |

### Внесённые изменения

${RANGE_TEXT}

${CHANGES}

### Установка

1. Скачайте \`${JAR_FILE##*/}\` из раздела **Assets** ниже.
2. Положите файл в папку \`mods\` сервера.
3. Убедитесь, что на сервере установлены плагины приватов (WorldGuard, GriefPreventionPlus или совместимые).
4. Перезапустите сервер. Конфигурация создаётся в \`config/Events/\`.
5. На клиент этот мод ставить не нужно.

### Файлы релиза

- \`${JAR_FILE##*/}\` — рабочий мод для сервера ${MC_VERSION} (реобфусцирован под SRG-имена).
- \`EventHelper-${VERSION}-dev.jar\` — версия для среды разработки (деобфусцированная).
- \`EventHelper-${VERSION}-sources.jar\` — исходный код.

### Контрольная сумма

\`\`\`text
SHA-256 (${JAR_FILE##*/}):
${SHA256}
\`\`\`

---

Сборка выполнена автоматически GitHub Actions после внесения изменений в ветку \`1.7.10\`.
Репозиторий: https://github.com/${REPO}
EOF
