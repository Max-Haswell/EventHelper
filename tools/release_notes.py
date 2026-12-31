#!/usr/bin/env python3
"""Compose the body of a GitHub Release.

Usage:  python3 tools/release_notes.py <tag>  > notes.md

The layout is fixed (see RELEASES.md) - every release page looks exactly like v1:

    ### Внесённые изменения          <- table: #, description, link to the commit
    ---
    ### Установка                    <- how to install the jars from the release
    ---
    Полный список коммитов: [prev...tag]   <- only when a previous version tag exists

The table is hand-written in release-notes/<tag>.md when that file exists; otherwise it is
generated from the git history between the previous version tag and <tag> (at most AUTO_LIMIT
rows). Section headings are third level on purpose: the release title already is the top one.

Environment: GITHUB_REPOSITORY (owner/repo) - defaults to Max-Haswell/EventHelper.
"""

import os
import re
import subprocess
import sys

REPO = os.environ.get("GITHUB_REPOSITORY", "Max-Haswell/EventHelper")
MOD_NAME = "EventHelper"
MC_VERSION = "1.7.10"
FORGE_VERSION = "10.13.4.1614"
AUTO_LIMIT = 40  # never list the whole history on the page
FORK_TAG = re.compile(r"^v\d+$")  # fork releases are v1, v2, v3 …


def git(*args: str) -> str:
    return subprocess.check_output(
        ["git", *args], text=True, stderr=subprocess.DEVNULL
    ).strip()


def previous_tag(tag: str) -> str:
    """The highest version tag reachable from <tag>, excluding <tag> itself."""
    # The tag may not exist yet when the notes are previewed locally, so resolve it to a commit
    # first and fall back to HEAD.
    try:
        target = git("rev-parse", "--verify", "--quiet", tag + "^{commit}")
    except subprocess.CalledProcessError:
        target = "HEAD"

    try:
        tags = git("tag", "--sort=-v:refname", "--merged", target).splitlines()
    except subprocess.CalledProcessError:
        return ""
    for candidate in tags:
        if candidate and candidate != tag and FORK_TAG.match(candidate):
            return candidate
    return ""


def commit_rows(tag: str, prev: str) -> list[tuple[str, str]]:
    revision_range = f"{prev}..{tag}" if prev else tag
    try:
        raw = git("log", "--no-merges", "--pretty=%h%x1f%H%x1f%s", revision_range)
    except subprocess.CalledProcessError:
        return []
    rows = []
    for line in raw.splitlines():
        short, full, subject = (line.split("\x1f", 2) + ["", ""])[:3]
        subject = subject.replace("|", "\\|").strip()
        if not subject:
            continue
        rows.append((subject, short, full))
    return rows[:AUTO_LIMIT]


def auto_table(tag: str, prev: str) -> str:
    rows = commit_rows(tag, prev)
    if not rows:
        return "_Коммиты для этого релиза не найдены._\n"

    out = ["| # | Описание изменений | Коммит |", "| --- | --- | --- |"]
    for number, (subject, short, _full) in enumerate(rows, start=1):
        out.append(f"| {number} | {subject} | [{short}](https://github.com/{REPO}/commit/{_full}) |")
    return "\n".join(out) + "\n"


def curated_notes(tag: str) -> str:
    path = os.path.join("release-notes", f"{tag}.md")
    if os.path.exists(path):
        with open(path, encoding="utf-8") as handle:
            return handle.read().strip() + "\n"
    return ""


def install_section(tag: str) -> str:
    jar = f"{MOD_NAME}-{tag}.jar"
    return f"""### Установка

1. Скачайте `{jar}` (раздел Assets ниже).
2. Поместите его в папку `mods/` сервера Minecraft {MC_VERSION} (Forge {FORGE_VERSION} или новее, Java 8,
   Cauldron/KCauldron — мод серверный и требует Bukkit-совместимого ядра).
3. Убедитесь, что в `mods/` лежит только один файл мода: `-dev` и `-sources` — это вспомогательные
   артефакты для разработки, а не для игры.
"""


def commit_list_footer(tag: str, prev: str) -> str:
    if not prev:
        return ""
    return (
        f"---\n\nПолный список коммитов: "
        f"[{prev}...{tag}](https://github.com/{REPO}/compare/{prev}...{tag})\n"
    )


def compose(tag: str) -> str:
    prev = previous_tag(tag)
    curated = curated_notes(tag)
    parts = [
        "### Внесённые изменения\n",
        "\n",
        curated if curated else auto_table(tag, prev),
        "\n---\n\n",
        install_section(tag),
        commit_list_footer(tag, prev),
    ]
    body = "".join(parts).rstrip("\n") + "\n"
    # never leave a doubled blank line, the page is rendered from this text as is
    while "\n\n\n" in body:
        body = body.replace("\n\n\n", "\n\n")
    return body


def main() -> int:
    if len(sys.argv) != 2:
        print(__doc__, file=sys.stderr)
        return 2
    sys.stdout.write(compose(sys.argv[1]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
