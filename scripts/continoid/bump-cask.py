#!/usr/bin/env python3
"""Update the Homebrew cask for Continoid after a release.

The cask lives in the public tap continoid/homebrew-tap (Casks/continoid.rb). This script
rewrites its `version` and `sha256` for a release (and the livecheck regex, so it matches both the 1.0
tags and the older -rev.N ones) and, with --push, commits and pushes that change.

Usage:
  bump-cask.py --version V --dmg FILE [--push]       use a DMG already on disk (release.sh does this)
  bump-cask.py --tag TAG [--push]                    download the DMG of a published release first
  bump-cask.py --version V --dmg FILE --cask-file F  edit a local copy of the cask, no git

Options:
  --cask-file F   edit this file in place (default with --push: a fresh clone of the tap)
  --arch A        update arm (default) or intel; the other architecture keeps its version
  --push          clone the tap, edit, commit and push; the token comes from GH_TOKEN (or GITHUB_TOKEN)
  --tap-repo R    tap repository (or set CONTINOID_HOMEBREW_TAP)
  --dry-run       print the new cask lines and change nothing
  --force         also accept a version that is not newer than the cask's

Standard library only. The token is passed to git through the environment, never on a command line,
and is never printed.
"""

import argparse
import base64
import hashlib
import os
import re
import subprocess
import sys
import tempfile
import urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import versions  # noqa: E402

REPO_ROOT = Path(__file__).resolve().parents[2]
PROPERTIES_PATH = REPO_ROOT / "continoid-edition.properties"
CASK_PATH_IN_TAP = "Casks/continoid.rb"
DEFAULT_TAP_REPO = "continoid/homebrew-tap"
GIT_AUTHOR_NAME = "Continoid releases"
GIT_AUTHOR_EMAIL = "continoid-releases@users.noreply.github.com"

SHA256_PATTERN = re.compile(r"^[0-9a-f]{64}$")
VERSION_LINE = re.compile(r'^(\s*version\s+)"([^"]*)"(\s*)$', re.MULTILINE)
SHA256_LINE = re.compile(r'^(\s*sha256\s+)"([^"]*)"(\s*)$', re.MULTILINE)
ARCH_BLOCK = re.compile(r"^  on_(arm|intel) do\n.*?^  end$", re.MULTILINE | re.DOTALL)
# livecheck: the release tags it accepts. Tags from 1.0 (v1.0.0, v1.0.0-beta.2) and before it (v0.11.0-rev.1-beta.3).
LIVECHECK_LINE = re.compile(r'^(\s*regex\()/[^\n]*/i(\)\s*)$', re.MULTILINE)
LIVECHECK_REGEX = r"/^v?(\d+(?:\.\d+)+(?:-rev\.\d+)?(?:-beta\.\d+)?)$/i"


class BumpError(Exception):
    pass


def version_key(version: str) -> tuple:
    """Sort key across both schemes: 0.11.0-rev.1-beta.3 < 1.0.0-beta.1 < 1.0.0 < 1.0.1-beta.1. A beta sorts
    before the stable release it leads to. Nightly builds are never put in the cask."""
    if versions.channel_of(version) not in ("stable", "beta"):
        raise BumpError(f"{version!r} is not a stable or beta version (for example 1.0.0 or 1.0.0-beta.3)")
    return versions.sort_key(version)


def architecture_block(text: str, architecture: str) -> re.Match | None:
    blocks = list(ARCH_BLOCK.finditer(text))
    if not blocks and architecture == "arm":  # legacy single-architecture casks
        return None
    matches = [block for block in blocks if block.group(1) == architecture]
    if len(matches) != 1:
        raise BumpError(f"expected exactly one on_{architecture} block in the cask, found {len(matches)}")
    return matches[0]


def current_cask_version(text: str, architecture: str = "arm") -> str:
    block = architecture_block(text, architecture)
    matches = VERSION_LINE.findall(block.group() if block else text)
    if len(matches) != 1:
        raise BumpError(f"expected exactly one version line in the cask, found {len(matches)}")
    return matches[0][1]


def rewrite_cask(text: str, version: str, sha256: str, architecture: str = "arm") -> str:
    """Replace the selected architecture's version and checksum, preserving the other architecture."""
    version_key(version)
    if not SHA256_PATTERN.match(sha256):
        raise BumpError("sha256 must be 64 lowercase hex digits")
    block = architecture_block(text, architecture)
    selected = block.group() if block else text
    for pattern, name in ((VERSION_LINE, "version"), (SHA256_LINE, "sha256")):
        if len(pattern.findall(selected)) != 1:
            raise BumpError(f"expected exactly one {name} line for {architecture}, found {len(pattern.findall(selected))}")
    selected = VERSION_LINE.sub(lambda m: f'{m.group(1)}"{version}"{m.group(3)}', selected)
    selected = SHA256_LINE.sub(lambda m: f'{m.group(1)}"{sha256}"{m.group(3)}', selected)
    text = text[:block.start()] + selected + text[block.end():] if block else selected
    # A livecheck regex from before 1.0 only knew -rev.N tags; widen it (at most one regex line, left alone if absent).
    if len(LIVECHECK_LINE.findall(text)) == 1:
        text = LIVECHECK_LINE.sub(lambda m: f"{m.group(1)}{LIVECHECK_REGEX}{m.group(2)}", text)
    return text


def sha256_of(path: Path) -> str:
    digest = hashlib.sha256()
    with open(path, "rb") as handle:
        for chunk in iter(lambda: handle.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def load_properties(path: Path = PROPERTIES_PATH) -> dict[str, str]:
    values = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            key, _, value = line.partition("=")
            values[key] = value
    return values


def version_from_tag(tag: str) -> str:
    version = tag[1:] if tag.startswith("v") else tag
    version_key(version)
    return version


def release_dmg_url(props: dict[str, str], tag: str, version: str, architecture: str = "arm") -> str:
    suffix = "-x86_64" if architecture == "intel" else ""
    return f"https://github.com/{props['GITHUB_REPO']}/releases/download/{tag}/{props['EDITION_ASSET_PREFIX']}-{version}-macOS{suffix}.dmg"


def download(url: str, target: Path) -> None:
    request = urllib.request.Request(url, headers={"User-Agent": "continoid-bump-cask"})
    with urllib.request.urlopen(request, timeout=120) as response, open(target, "wb") as out:
        while True:
            chunk = response.read(1 << 20)
            if not chunk:
                break
            out.write(chunk)


def git(args: list[str], cwd: Path | None = None, token: str | None = None) -> str:
    env = dict(os.environ, GIT_TERMINAL_PROMPT="0")
    if token:
        header = "Authorization: Basic " + base64.b64encode(f"x-access-token:{token}".encode()).decode()
        env.update(GIT_CONFIG_COUNT="2", GIT_CONFIG_KEY_0="http.extraheader", GIT_CONFIG_VALUE_0=header,
                   GIT_CONFIG_KEY_1="credential.helper", GIT_CONFIG_VALUE_1="")
    result = subprocess.run(["git", *args], cwd=cwd, env=env, capture_output=True, text=True)
    if result.returncode != 0:
        message = (result.stderr or result.stdout).strip()
        if token:
            message = message.replace(token, "***")
        raise BumpError(f"git {args[0]} failed: {message}")
    return result.stdout


def tap_url(tap: str) -> str:
    return f"https://github.com/{tap}.git"


def apply_to_text(text: str, version: str, sha256: str, force: bool, architecture: str = "arm") -> str | None:
    """Return the new cask text, or None when it already matches. Refuses a version older than the cask's."""
    current = current_cask_version(text, architecture)
    if not force and version_key(version) < version_key(current):
        raise BumpError(f"the cask is already at {current}, which is newer than {version}; use --force to go back")
    new_text = rewrite_cask(text, version, sha256, architecture)
    return None if new_text == text else new_text


def push_to_tap(tap: str, version: str, sha256: str, token: str, force: bool, architecture: str = "arm") -> bool:
    with tempfile.TemporaryDirectory(prefix="continoid-tap-") as tmp:
        clone = Path(tmp) / "tap"
        git(["clone", "--quiet", "--depth", "1", tap_url(tap), str(clone)], token=token)
        cask = clone / CASK_PATH_IN_TAP
        if not cask.is_file():
            raise BumpError(f"{CASK_PATH_IN_TAP} not found in {tap}")
        new_text = apply_to_text(cask.read_text(encoding="utf-8"), version, sha256, force, architecture)
        if new_text is None:
            return False
        cask.write_text(new_text, encoding="utf-8")
        git(["add", CASK_PATH_IN_TAP], cwd=clone)
        git(["-c", f"user.name={GIT_AUTHOR_NAME}", "-c", f"user.email={GIT_AUTHOR_EMAIL}", "commit", "--quiet", "-m",
             f"continoid {version}"], cwd=clone)
        git(["push", "--quiet", "origin", "HEAD"], cwd=clone, token=token)
        return True


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description="Update the continoid Homebrew cask for a release.")
    parser.add_argument("--version", help="release version, for example 1.0.0")
    parser.add_argument("--dmg", help="the release's macOS DMG on disk")
    parser.add_argument("--tag", help="a published release tag; its DMG is downloaded")
    parser.add_argument("--cask-file", help="edit this local cask file in place")
    parser.add_argument("--arch", choices=("arm", "intel"), default="arm", help="architecture to update (default: arm)")
    parser.add_argument("--push", action="store_true", help="clone the tap, commit and push")
    parser.add_argument("--tap-repo", default=os.environ.get("CONTINOID_HOMEBREW_TAP", DEFAULT_TAP_REPO))
    parser.add_argument("--dry-run", action="store_true")
    parser.add_argument("--force", action="store_true")
    args = parser.parse_args(argv)
    try:
        if not args.push and not args.cask_file and not args.dry_run:
            raise BumpError("pass --push (clone the tap) or --cask-file (edit a local file)")
        if bool(args.dmg) == bool(args.tag):
            raise BumpError("pass exactly one of --dmg and --tag")
        version = args.version or (version_from_tag(args.tag) if args.tag else None)
        if not version:
            raise BumpError("--version is required with --dmg")
        version_key(version)
        if args.tag and args.version and version_from_tag(args.tag) != args.version:
            raise BumpError(f"tag {args.tag} does not match version {args.version}")
        with tempfile.TemporaryDirectory(prefix="continoid-dmg-") as tmp:
            if args.dmg:
                dmg = Path(args.dmg)
                if not dmg.is_file():
                    raise BumpError(f"{dmg} not found")
            else:
                dmg = Path(tmp) / "release.dmg"
                download(release_dmg_url(load_properties(), args.tag, version, args.arch), dmg)
            sha256 = sha256_of(dmg)
        print(f"cask continoid ({args.arch}): version {version}, sha256 {sha256}")
        if args.dry_run:
            return 0
        if args.cask_file:
            path = Path(args.cask_file)
            new_text = apply_to_text(path.read_text(encoding="utf-8"), version, sha256, args.force, args.arch)
            if new_text is None:
                print("cask already up to date")
            else:
                path.write_text(new_text, encoding="utf-8")
                print(f"updated {path}")
        if args.push:
            token = os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN")
            if not token:
                raise BumpError("--push needs GH_TOKEN (or GITHUB_TOKEN) in the environment")
            if not args.tap_repo:
                raise BumpError("--push needs --tap-repo or CONTINOID_HOMEBREW_TAP")
            changed = push_to_tap(args.tap_repo, version, sha256, token, args.force, args.arch)
            print(f"pushed continoid {version} to {args.tap_repo}" if changed else "tap already up to date")
        return 0
    except (BumpError, OSError) as error:
        print(f"bump-cask: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
