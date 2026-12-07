"""Launch the installed pack, or Prism's matching ForgeWrapper without any mods."""
import hashlib
import json
import os
from pathlib import Path
import re
import runpy
import shutil
import subprocess
import sys
import time
from urllib.request import urlopen
from zipfile import ZipFile

import minecraft_launcher_lib as launcher

ROOT = Path(__file__).resolve().parents[2]
WORK = Path(os.environ["RUNNER_TEMP"]) / "axis"
GAME = WORK / "game"
INSTALL = WORK / "minecraft"


def get(url, path, sha1):
    if not path.exists() or hashlib.sha1(path.read_bytes()).hexdigest() != sha1:
        with urlopen(url, timeout=90) as resp:
            data = resp.read()
        if hashlib.sha1(data).hexdigest() != sha1:
            raise ValueError(f"Digest mismatch for {url}")
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)


def prism_profile(version):
    # Prism supplies this classpath, the wrapper reads the official installer profile and runs its processors.
    # A CI runner has no signed-in Prism account. Exercise the Java entry point directly.
    hashes = {
        "21.1.259": "66e6f99a4ef48378eb81a87d12c0c9c0b6a47727c0e98dddb3e90aace38a3ae6",
        "21.1.267": "29a7629f3da4645c2cfa2ddc38d9aa3ee83a0e7815689b5139a5d5497ed87c84",
    }
    with urlopen(f"https://meta.prismlauncher.org/v1/net.neoforged/{version}.json") as r:
        raw = r.read()
    if hashlib.sha256(raw).hexdigest() != hashes[version]:
        raise ValueError("Prism component metadata changed; review the wrapper and processor versions")
    prism = json.loads(raw)
    libs = INSTALL / "libraries"
    for lib in prism["mavenFiles"] + prism["libraries"]:
        coordinate, _, extension = lib["name"].partition("@")
        group, artifact, ver, *classifier = coordinate.split(":")
        jar = "-".join([artifact, ver, *classifier]) + "." + (extension or "jar")
        path = libs / group.replace(".", "/") / artifact / ver / jar
        download = lib["downloads"]["artifact"]
        get(download["url"], path, download["sha1"])
    profile = {"id": "prism-control", "inheritsFrom": "1.21.1", "jar": "1.21.1",
               "mainClass": prism["mainClass"], "minecraftArguments": prism["minecraftArguments"],
               "libraries": prism["libraries"]}
    path = INSTALL / "versions/prism-control/prism-control.json"
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(profile))
    vanilla = libs / "com/mojang/minecraft/1.21.1/minecraft-1.21.1-client.jar"
    vanilla.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy(INSTALL / "versions/1.21.1/1.21.1.jar", vanilla)
    return profile["id"], vanilla


def check_title(proc):
    # A live TitleScreen after texture atlas creation distinguishes startup from FML discovery.
    for _ in range(100):
        if proc.poll() is not None:
            raise RuntimeError(f"ForgeWrapper client exited with {proc.returncode}")
        time.sleep(5)
        log = GAME / "logs/latest.log"
        if not log.exists() or "Created:" not in log.read_text(errors="replace"):
            continue
        hist = subprocess.check_output(["jcmd", str(proc.pid), "GC.class_histogram"], text=True)
        if re.search(r"\s[1-9]\d*\s+\d+\s+net\.minecraft\.client\.gui\.screens\.TitleScreen\s", hist):
            print("ForgeWrapper loaded Minecraft and reached TitleScreen", flush=True)
            proc.terminate()
            proc.wait()
            return
    raise TimeoutError("ForgeWrapper never reached its title screen")


def exercise_processor_cache(command):
    """Isolate a damaged processor output in this runner's disposable install."""
    patched, = (INSTALL / "libraries/net/neoforged/neoforge").glob("*/*-client.jar")
    original_size = patched.stat().st_size
    for attempt in ("damaged", "regenerated"):
        evidence = WORK / "cache-test" / attempt
        evidence.mkdir(parents=True)
        if attempt == "damaged":
            # Drop the ZIP central directory, as in an interrupted file copy.
            with patched.open("r+b") as f:
                f.truncate(original_size - 256)
        else:
            patched.rename(patched.with_suffix(".damaged"))
        with (evidence / "console.log").open("w") as out:
            proc = subprocess.Popen(command, cwd=GAME, stdout=out, stderr=subprocess.STDOUT)
            try:
                if attempt == "damaged":
                    if proc.wait(timeout=180) == 0:
                        raise RuntimeError("ForgeWrapper accepted the damaged installation")
                else:
                    check_title(proc)
            finally:
                if proc.poll() is None:
                    proc.kill()
                    proc.wait()
                shutil.copytree(GAME / "logs", evidence / "logs", dirs_exist_ok=True)
        if attempt == "damaged":
            output = (evidence / "console.log").read_text(errors="replace")
            for symptom in ("Cache Hit!", "Actual version: '[MISSING]'", "NoClassDefFoundError: net/minecraft/client/gui/screens/LoadingOverlay"):
                if symptom not in output:
                    raise RuntimeError(f"Damaged-cache control did not reproduce {symptom}")
        print(f"Processor cache experiment: {attempt} outcome confirmed", flush=True)


def main(label):
    if sys.platform != "win32" or os.getenv("GITHUB_ACTIONS") != "true":
        sys.exit("Client tests run only on GitHub Windows runners")
    GAME.mkdir(parents=True)
    INSTALL.mkdir()
    opts = runpy.run_path(str(ROOT / "mods/axismundi/neoforge/src/playtest/supervisor.py"))["OPTIONS"]
    (GAME / "options.txt").write_text("".join(f"{k}:{v}\n" for k, v in opts.items()))
    args = ["-Xmx5G", "-Dchunks3.far.detail=4", "-Daxis.packTest=true"]
    diagnostic = label in ("plain-NeoForge", "original-b944312")
    wrapper = diagnostic or label in ("NeoForge", "Pirut-QOL")
    cb = {"setStatus": lambda s: print(s, flush=True) if not s.startswith("Download ") else None}
    if wrapper:
        launcher.install.install_minecraft_version("1.21.1", INSTALL, callback=cb)
        version, vanilla = prism_profile("21.1.267" if label == "Pirut-QOL" else "21.1.259")
        args.append("-Dforgewrapper.librariesDir=" + str(INSTALL / "libraries"))
    if label == "original-b944312":
        pack = ROOT / ".github/axis-packs/fixtures/Axis-Mundi-Playtest-b944312.mrpack"
        if hashlib.sha256(pack.read_bytes()).hexdigest() != "99369eb0ef3254c5bb93886ce09cfd4813acd851b660020bca587a0887e7a817":
            raise ValueError("Original reproduction pack changed")
    elif not diagnostic:
        pack, = Path("artifacts").glob(f"Axis-Mundi-{label}-???????.mrpack")
    if label != "plain-NeoForge":
        launcher.mrpack.install_mrpack(pack, INSTALL, GAME, callback=cb,
                mrpack_install_options={"skipDependenciesInstall": wrapper})
        if not wrapper:
            version = launcher.mrpack.get_mrpack_launch_version(pack)
    if not diagnostic:
        driver, = Path("drivers").glob("*pack-test.jar" if wrapper else "*retail-test.jar")
        shutil.copy(driver, GAME / "mods")
        with ZipFile(pack) as archive:
            for f in json.loads(archive.read("modrinth.index.json"))["files"]:
                assert hashlib.sha512((GAME / f["path"]).read_bytes()).hexdigest() == f["hashes"]["sha512"]
    options = {"username": "AxisTester", "uuid": "1dfea4f552783d47a6a798a16d033845", "token": "0",
               "gameDirectory": str(GAME), "customResolution": True, "resolutionWidth": "854",
               "resolutionHeight": "480", "executablePath": shutil.which("java"), "jvmArguments": args}
    cmd = launcher.command.get_minecraft_command(version, INSTALL, options)
    if wrapper:
        cp = cmd.index("-cp") + 1
        cmd[cp] = cmd[cp].replace(str(INSTALL / "versions/1.21.1/1.21.1.jar"), str(vanilla))
    # A Java argfile also handles classpaths exceeding Windows' command-line limit.
    argfile = WORK / "launch.args"
    argfile.write_text("\n".join(json.dumps(arg) for arg in cmd[1:]), encoding="utf-8")
    console = WORK / "console.log"
    with console.open("w") as output:
        proc = subprocess.Popen([cmd[0], "@" + str(argfile)], cwd=GAME, stdout=output, stderr=subprocess.STDOUT)
        try:
            if diagnostic:
                check_title(proc)
            elif proc.wait(timeout=900) != 0:
                raise RuntimeError(f"Client exited with {proc.returncode}")
        finally:
            if proc.poll() is None:
                proc.kill()
                proc.wait()
            print(console.read_text(errors="replace")[-6000:])
            if wrapper:
                debug = GAME / "logs/debug.log"
                if debug.exists():
                    locator = [line for line in debug.read_text(errors="replace").splitlines()
                               if re.search(r"locator|client provider|minecraft.*jar|corrupted.installation", line, re.I)]
                    (WORK / "locator.log").write_text("\n".join(locator), encoding="utf-8")
                for path in sorted((INSTALL / "libraries").rglob("*.jar")):
                    if path.name.endswith(("-client.jar", "-srg.jar", "-extra.jar")):
                        print(path.name, path.stat().st_size, hashlib.sha1(path.read_bytes()).hexdigest())
    if label == "Pirut-QOL":
        log = (GAME / "logs/latest.log").read_text(errors="replace")
        failures = [line for line in log.splitlines() if re.search(
            r"Mixin apply failed|Mixin transformation .* failed|InvalidMixinException|InjectionError|/FATAL\]", line, re.I)]
        if failures:
            raise RuntimeError("QOL client reported mixin or fatal errors:\n" + "\n".join(failures))
    if label == "original-b944312":
        shutil.copytree(GAME / "logs", WORK / "cache-test/clean/logs")
        exercise_processor_cache([cmd[0], "@" + str(argfile)])
    if not diagnostic:
        if "AXIS PACK PASS stepped out" not in console.read_text(errors="replace"):
            raise RuntimeError("Driver did not complete")
        png = (GAME / "screenshots/axis-pause.png").read_bytes()
        if (int.from_bytes(png[16:20], "big"), int.from_bytes(png[20:24], "big")) != (854, 480):
            raise ValueError("Wrong pause screenshot size")


if __name__ == "__main__":
    main(sys.argv[1])
