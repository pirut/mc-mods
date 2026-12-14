"""Builds Microcosm test modpacks (.mrpack) from this checkout's production jars: Microcosm and Chunks3 for
NeoForge, and for Fabric with Fabric API from Modrinth. Imports into Prism Launcher or the Modrinth app."""
import hashlib
import json
from pathlib import Path
import re
import subprocess
from urllib.request import urlopen
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "build/microcosm-packs"
LOCK = json.loads((ROOT / ".github/axis-packs/modrinth-lock.json").read_text())


def fabric_api():
    pin = LOCK["fabric-api"]
    with urlopen("https://api.modrinth.com/v2/version/" + pin["version"], timeout=60) as response:
        version = json.load(response)
    file, = (f for f in version["files"] if f["primary"])
    hashes = {key: pin[key] for key in ("sha1", "sha512")}
    if file["hashes"] != hashes:
        raise ValueError("Fabric API file changed on Modrinth")
    return {"path": "mods/" + file["filename"], "downloads": [file["url"]], "hashes": hashes,
            "env": {"client": "required", "server": "required"}, "fileSize": file["size"]}


def jars(loader):
    entries = {}
    for mod in ("microcosm", "chunks3"):
        path = ROOT / "mods" / mod
        version = re.search(r"^mod_version=(.+)$", (path / "gradle.properties").read_text(), re.M)[1]
        jar = path / loader / "build/libs" / f"{mod}-{loader}-1.21.1-{version}.jar"
        with ZipFile(jar) as z:
            if any(driver in name for name in z.namelist() for driver in ("microcosmshots", "microcosmsmoke")):
                raise ValueError(f"Test driver in release jar {jar}")
        entries["overrides/mods/" + jar.name] = jar.read_bytes()
    return entries


def build():
    sha = subprocess.check_output(["git", "rev-parse", "--short=7", "HEAD"], text=True).strip()
    OUT.mkdir(parents=True, exist_ok=True)
    # Match the standard Axis Mundi test packs that use the same Chunks3 jars and Fabric API lock.
    # NeoForge matches the Gradle build. Fabric Loader 0.16.14 is the compile-time minimum,
    # while the pack pins 0.20.1 so every launcher installs the same runtime.
    for label, loader, deps, files in (("NeoForge", "neoforge", {"neoforge": "21.1.259"}, []),
                                       ("Fabric", "fabric", {"fabric-loader": "0.20.1"}, [fabric_api()])):
        entries = jars(loader)
        index = {"formatVersion": 1, "game": "minecraft", "name": f"Microcosm test ({label})",
                 "versionId": f"{sha}-{label}", "summary": "Microcosm alpha test build: the shrink ray mod.",
                 "dependencies": {"minecraft": "1.21.1", **deps}, "files": files}
        entries["modrinth.index.json"] = json.dumps(index, indent=2).encode()
        target = OUT / f"Microcosm-test-{label}-{sha}.mrpack"
        with ZipFile(target, "w") as z:
            for name, content in sorted(entries.items()):
                z.writestr(ZipInfo(name), content, compress_type=ZIP_DEFLATED)
        print(hashlib.sha256(target.read_bytes()).hexdigest(), target.name, target.stat().st_size)


if __name__ == "__main__":
    build()
