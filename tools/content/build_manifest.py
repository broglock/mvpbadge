"""Writes content/manifest.json, the list the app checks for new badge content.

The app (ContentUpdater) fetches this file from the repo's default branch, compares each entry's
checksum against its cached copy, and downloads only what differs. Run this after adding or
changing a clip, then commit both the clip and the manifest.

    python tools/content/build_manifest.py [--dirs clips,sounds] [--out content/manifest.json]
"""
import hashlib
import io
import json
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
ASSETS = os.path.join("app", "src", "main", "assets")


def arg(name, default):
    return sys.argv[sys.argv.index(name) + 1] if name in sys.argv else default


def main():
    dirs = [d.strip() for d in arg("--dirs", "clips").split(",") if d.strip()]
    out = arg("--out", os.path.join("content", "manifest.json"))

    files = []
    for d in dirs:
        folder = os.path.join(ROOT, ASSETS, d)
        if not os.path.isdir(folder):
            sys.exit(f"{folder}: no such folder")
        for name in sorted(os.listdir(folder)):
            full = os.path.join(folder, name)
            if not os.path.isfile(full) or name.startswith("."):
                continue
            data = io.open(full, "rb").read()
            files.append({
                # where the app caches it, matching the asset path it overrides
                "path": f"{d}/{name}",
                # where to fetch it from, relative to the repo root
                "source": f"{ASSETS}/{d}/{name}".replace(os.sep, "/"),
                "sha256": hashlib.sha256(data).hexdigest(),
                "bytes": len(data),
            })

    target = os.path.join(ROOT, out)
    os.makedirs(os.path.dirname(target), exist_ok=True)
    io.open(target, "w", encoding="utf-8", newline="\n").write(
        json.dumps({"files": files}, indent=2) + "\n")
    total = sum(f["bytes"] for f in files)
    print(f"{out}: {len(files)} files, {total / 1024:.0f} KB")
    for f in files:
        print(f"  {f['bytes']:>8}  {f['path']}")


if __name__ == "__main__":
    main()
