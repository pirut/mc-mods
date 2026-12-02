#!/usr/bin/env python3
"""Refresh Chunks3's in-game Credits list (assets/chunks3/credits/credits.json).

The Credits page of Chunks3's settings shows three lists:

1. Software and ideas: every section of mods/chunks3/CREDITS.md, with its "Thank you" line.
2. Issue reporters: every GitHub user who opened a Chunks3 issue in pirut/mc-mods (labelled
   mod:chunks3, or naming Chunks3 in its title).
3. Code contributors: every author of a merged pull request that changed mods/chunks3, plus the
   people named under "## Contributors" in CREDITS.md.

Bots and the repository owner (the mod's author) are left out of lists 2 and 3. The release
workflow runs this script just before it builds a Chunks3 release; the checked-in file is what a
build without network access uses. Earth Platform's scripts/update_credits.py is the same tool for
Earth. Run it by hand with:

    GH_TOKEN=... python3 mods/chunks3/tools/update_credits.py [--repo pirut/mc-mods]

With no token it tries `gh auth token`. With --offline it only rebuilds list 1 from CREDITS.md and
keeps the people already in the file. It never fails a build: if GitHub can't be reached it says
so and keeps the people already in the file.
"""
import argparse
import json
import os
import re
import subprocess
import sys
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CREDITS_MD = ROOT / "CREDITS.md"
OUT = ROOT / "common/src/main/resources/assets/chunks3/credits/credits.json"
MOD = "chunks3"
MOD_PATH = "mods/chunks3/"

# CREDITS.md sections that aren't a source to thank on the Credits screen.
SKIP_SECTIONS = {"contributors", "trademarks"}
# Chunks3 uses no map data: every CREDITS.md section is software and ideas.
SOFTWARE_FROM = ""


def plain(text: str) -> str:
    """Markdown to the plain text the game draws: links keep their words, emphasis and code marks go."""
    text = re.sub(r"!\[[^\]]*\]\([^)]*\)", "", text)
    text = re.sub(r"\[([^\]]+)\]\([^)]*\)", r"\1", text)
    text = re.sub(r"\*\*|__|`", "", text)
    text = re.sub(r"(?<!\w)\*(?!\s)([^*]+)(?<!\s)\*(?!\w)", r"\1", text)
    return re.sub(r"\s+", " ", text).strip()


def first_sentence(text: str) -> str:
    match = re.match(r"(.+?[.!?])(\s|$)", text)
    return match.group(1) if match else text


def sections(markdown: str):
    """(heading, paragraphs) for every '## ' section of CREDITS.md, in order."""
    out, heading, paragraphs, current = [], None, [], []
    for line in markdown.splitlines() + ["## end"]:
        if line.startswith("## "):
            if current:
                paragraphs.append(" ".join(current))
            if heading is not None:
                out.append((heading, paragraphs))
            heading, paragraphs, current = line[3:].strip(), [], []
        elif not line.strip():
            if current:
                paragraphs.append(" ".join(current))
            current = []
        elif heading is not None:
            current.append(line.strip())
    return out


def data_entries(markdown: str):
    """The Data and Software groups: a name and a one-line thank-you for each CREDITS.md section."""
    data, software, in_software = [], [], False
    for heading, paragraphs in sections(markdown):
        key = heading.lower()
        if key.startswith(SOFTWARE_FROM):
            in_software = True
        if key in SKIP_SECTIONS or key == "end":
            continue
        thanks = next((p for p in paragraphs if p.startswith("**Thank you**")), None)
        if thanks:
            line = plain(thanks)
        else:
            body = next((p for p in paragraphs if not p.startswith("**What it gives")), "")
            line = first_sentence(plain(body))
        name = plain(re.sub(r"\s*\((downloaded while you play|bundled)\)\s*$", "", heading))
        (software if in_software else data).append({"name": name, "thanks": line})
    return data, software


def hand_landed_contributors(markdown: str):
    """Names bolded at the start of a paragraph under '## Contributors' in CREDITS.md."""
    for heading, paragraphs in sections(markdown):
        if heading.lower() == "contributors":
            return [m.group(1) for p in paragraphs for m in [re.match(r"\*\*([^*]+)\*\*", p)] if m]
    return []


def token():
    for name in ("GH_TOKEN", "GITHUB_TOKEN"):
        if os.environ.get(name):
            return os.environ[name]
    try:
        return subprocess.run(["gh", "auth", "token"], capture_output=True, text=True, check=True).stdout.strip() or None
    except (OSError, subprocess.CalledProcessError):
        return None


def get(url: str, auth):
    request = urllib.request.Request(url, headers={"Accept": "application/vnd.github+json", "User-Agent": "chunks3-credits"})
    if auth:
        request.add_header("Authorization", f"Bearer {auth}")
    with urllib.request.urlopen(request, timeout=30) as response:
        return json.load(response)


def about_chunks3(item) -> bool:
    return any(label.get("name") == f"mod:{MOD}" for label in item.get("labels", [])) or MOD in (item.get("title") or "").lower()


def touches_chunks3(repo: str, number: int, auth) -> bool:
    page = 1
    while True:
        files = get(f"https://api.github.com/repos/{repo}/pulls/{number}/files?per_page=100&page={page}", auth)
        if any(f.get("filename", "").startswith(MOD_PATH) for f in files):
            return True
        if len(files) < 100:
            return False
        page += 1


def github_items(repo: str, auth):
    """Every issue and pull request in the repository (the issues endpoint returns both)."""
    items, page = [], 1
    while True:
        request = urllib.request.Request(
            f"https://api.github.com/repos/{repo}/issues?state=all&per_page=100&page={page}",
            headers={"Accept": "application/vnd.github+json", "User-Agent": "chunks3-credits"})
        if auth:
            request.add_header("Authorization", f"Bearer {auth}")
        with urllib.request.urlopen(request, timeout=30) as response:
            batch = json.load(response)
        items.extend(batch)
        if len(batch) < 100:
            return items
        page += 1


def is_bot(user) -> bool:
    return user.get("type") == "Bot" or user.get("login", "").endswith("[bot]")


def people(items, owner: str, extra_contributors, repo: str = "", auth=None):
    reporters, contributors = set(), set(extra_contributors)
    for item in items:
        user = item.get("user") or {}
        login = user.get("login")
        if not login or is_bot(user) or login.lower() == owner.lower():
            continue
        pull = item.get("pull_request")
        if pull is None:
            if about_chunks3(item):
                reporters.add(login)
        elif pull.get("merged_at") and (about_chunks3(item) or touches_chunks3(repo, item["number"], auth)):
            contributors.add(login)
    order = lambda names: sorted(names, key=lambda n: (n.lower(), n))
    return order(reporters), order(contributors)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--repo", default="pirut/mc-mods")
    parser.add_argument("--offline", action="store_true", help="don't ask GitHub; keep the people already in the file")
    parser.add_argument("--check", action="store_true", help="exit 1 if the data list in the file is out of date with CREDITS.md")
    args = parser.parse_args()

    markdown = CREDITS_MD.read_text(encoding="utf-8")
    data, software = data_entries(markdown)
    old = json.loads(OUT.read_text(encoding="utf-8")) if OUT.exists() else {}

    if args.check:
        stale = old.get("data") != data or old.get("software") != software
        if stale:
            print("credits.json is out of date with CREDITS.md: run python3 mods/chunks3/tools/update_credits.py --offline", file=sys.stderr)
        return 1 if stale else 0

    reporters, contributors = old.get("issueReporters", []), old.get("contributors", [])
    if not args.offline:
        try:
            owner, auth = args.repo.split("/")[0], token()
            reporters, contributors = people(github_items(args.repo, auth), owner, hand_landed_contributors(markdown), args.repo, auth)
        except (urllib.error.URLError, OSError, ValueError) as error:
            print(f"warning: GitHub could not be read ({error}); keeping the people already listed", file=sys.stderr)

    result = {
        "_comment": "Made by mods/chunks3/tools/update_credits.py from mods/chunks3/CREDITS.md and the GitHub issue tracker. Don't edit by hand.",
        "data": data,
        "software": software,
        "issueReporters": reporters,
        "contributors": contributors,
    }
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(result, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    print(f"{OUT.relative_to(ROOT)}: {len(data)} data sources, {len(software)} software credits, "
          f"{len(reporters)} issue reporters, {len(contributors)} contributors")
    return 0


if __name__ == "__main__":
    sys.exit(main())
