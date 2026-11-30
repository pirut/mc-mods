"""Build deterministic Axis Mundi mrpacks from this checkout's production jars."""
import hashlib
import json
from pathlib import Path
import re
import subprocess
from urllib.request import urlopen
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
OUT = ROOT / "build/axis-packs"
PACKS = {"NeoForge": [], "Fabric": ["fabric-api"], "Fabric-ImmersivePortals": ["fabric-api", "immersive-portals"]}


def dependency(pin):
    with urlopen("https://api.modrinth.com/v2/version/" + pin["version"], timeout=60) as response:
        version = json.load(response)
    file, = (file for file in version["files"] if file["primary"])
    hashes = {key: pin[key] for key in ("sha1", "sha512")}
    if file["hashes"] != hashes or "fabric" not in version["loaders"] or "1.21.1" not in version["game_versions"]:
        raise ValueError(f"Modrinth file changed for {pin['version']}")
    return {"path": "mods/" + file["filename"], "downloads": [file["url"]], "hashes": hashes,
            "env": {"client": "required", "server": "required"}, "fileSize": file["size"]}


def validate(index):
    # Strict subset of Modrinth format 1 used by the three release profiles.
    if index["formatVersion"] != 1 or index["game"] != "minecraft" or not index["versionId"] or not index["name"]:
        raise ValueError("Invalid index header")
    deps = index["dependencies"]
    if deps not in ({"minecraft": "1.21.1", "neoforge": "21.1.259"}, {"minecraft": "1.21.1", "fabric-loader": "0.20.1"}):
        raise ValueError(f"Unexpected loader dependencies: {deps}")
    for f in index["files"]:
        if not (re.fullmatch(r"mods/[\w.+-]+\.jar", f["path"]) and f["fileSize"] > 0
                and re.fullmatch("[0-9a-f]{40}", f["hashes"]["sha1"])
                and re.fullmatch("[0-9a-f]{128}", f["hashes"]["sha512"])
                and f["downloads"][0].startswith("https://cdn.modrinth.com/data/")
                and f["env"] == {"client": "required", "server": "required"}):
            raise ValueError(f"Invalid file entry: {f}")


def build():
    sha = subprocess.check_output(["git", "rev-parse", "--short=7", "HEAD"], text=True).strip()
    pins = json.loads((HERE / "modrinth-lock.json").read_text())
    files = {project: dependency(pin) for project, pin in pins.items()}
    OUT.mkdir(parents=True, exist_ok=True)
    for label, projects in PACKS.items():
        entries = {}
        loader = "neoforge" if label == "NeoForge" else "fabric"
        for mod in ("axismundi", "chunks3"):
            path = ROOT / "mods" / mod
            version = re.search(r"^mod_version=(.+)$", (path / "gradle.properties").read_text(), re.M)[1]
            jar = path / loader / "build/libs" / f"{mod}-{loader}-1.21.1-{version}.jar"
            with ZipFile(jar) as z:
                if any(re.search(r"/(playtest|retail)/|supervisor\.py|axisretailtest|axismundiplaytest", n, re.I) for n in z.namelist()):
                    raise ValueError(f"Driver in release jar {jar}")
            entries["overrides/mods/" + jar.name] = jar.read_bytes()
        if "immersive-portals" in projects:
            entries["overrides/config/immersive_portals.json"] = json.dumps({
                "netherPortalMode": "vanilla", "endPortalMode": "vanilla", "initialScreenShown": True}).encode()
        deps = {"neoforge": "21.1.259"} if loader == "neoforge" else {"fabric-loader": "0.20.1"}
        index = {"formatVersion": 1, "game": "minecraft", "name": f"Axis Mundi {label}",
                 "versionId": sha + "-" + label, "dependencies": {"minecraft": "1.21.1", **deps},
                 "files": [files[p] for p in projects]}
        validate(index)
        entries["modrinth.index.json"] = json.dumps(index, indent=2).encode()
        target = OUT / f"Axis-Mundi-{label}-{sha}.mrpack"
        with ZipFile(target, "w") as z:
            for name, content in sorted(entries.items()):
                z.writestr(ZipInfo(name), content, compress_type=ZIP_DEFLATED)
        print(hashlib.sha256(target.read_bytes()).hexdigest(), target.name)


if __name__ == "__main__":
    build()
