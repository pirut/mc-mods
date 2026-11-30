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


def prism_control():
    # Prism supplies this classpath, the wrapper reads the official installer profile and runs its processors.
    # A CI runner has no signed-in Prism account. Exercise the Java entry point directly.
    version = "21.1.259"
    with urlopen(f"https://meta.prismlauncher.org/v1/net.neoforged/{version}.json") as r:
        prism = json.load(r)
    libs = INSTALL / "libraries"
    for lib in prism["mavenFiles"] + prism["libraries"]:
        group, artifact, ver, *classifier = lib["name"].split(":")
        jar = "-".join([artifact, ver, *classifier]) + ".jar"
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


def check_control(proc):
    # A live TitleScreen and its language/accessibility buttons prove client initialization.
    for _ in range(100):
        if proc.poll() is not None:
            raise RuntimeError(f"Plain ForgeWrapper client exited with {proc.returncode}")
        time.sleep(5)
        log = GAME / "logs/latest.log"
        if not log.exists() or "Created:" not in log.read_text(errors="replace"):
            continue
        hist = subprocess.check_output(["jcmd", str(proc.pid), "GC.class_histogram"], text=True)
        if re.search(r"\s[1-9]\d*\s+\d+\s+net\.minecraft\.client\.gui\.screens\.TitleScreen\s", hist):
            print("Plain NeoForge loaded Minecraft and reached TitleScreen", flush=True)
            proc.terminate()
            proc.wait()
            return
    raise TimeoutError("Plain NeoForge never reached its title screen")


def main(label):
    if sys.platform != "win32" or os.getenv("GITHUB_ACTIONS") != "true":
        sys.exit("Client tests run only on GitHub Windows runners")
    GAME.mkdir(parents=True)
    INSTALL.mkdir()
    opts = runpy.run_path(str(ROOT / "mods/axismundi/neoforge/src/playtest/supervisor.py"))["OPTIONS"]
    (GAME / "options.txt").write_text("".join(f"{k}:{v}\n" for k, v in opts.items()))
    args = ["-Xmx5G", "-Dchunks3.far.detail=4", "-Daxis.packTest=true"]
    control = label == "plain-NeoForge"
    cb = {"setStatus": lambda s: print(s, flush=True) if not s.startswith("Download ") else None}
    if control:
        launcher.install.install_minecraft_version("1.21.1", INSTALL, callback=cb)
        version, vanilla = prism_control()
        args.append("-Dforgewrapper.librariesDir=" + str(INSTALL / "libraries"))
    else:
        pack, = Path("artifacts").glob(f"Axis-Mundi-{label}-???????.mrpack")
        launcher.mrpack.install_mrpack(pack, INSTALL, GAME, callback=cb)
        version = launcher.mrpack.get_mrpack_launch_version(pack)
        driver, = Path("drivers").glob("*pack-test.jar" if label == "NeoForge" else "*retail-test.jar")
        shutil.copy(driver, GAME / "mods")
        with ZipFile(pack) as archive:
            for f in json.loads(archive.read("modrinth.index.json"))["files"]:
                assert hashlib.sha512((GAME / f["path"]).read_bytes()).hexdigest() == f["hashes"]["sha512"]
    options = {"username": "AxisTester", "uuid": "1dfea4f552783d47a6a798a16d033845", "token": "0",
               "gameDirectory": str(GAME), "customResolution": True, "resolutionWidth": "854",
               "resolutionHeight": "480", "executablePath": shutil.which("java"), "jvmArguments": args}
    cmd = launcher.command.get_minecraft_command(version, INSTALL, options)
    if control:
        cp = cmd.index("-cp") + 1
        cmd[cp] = cmd[cp].replace(str(INSTALL / "versions/1.21.1/1.21.1.jar"), str(vanilla))
    # A Java argfile also handles classpaths exceeding Windows' command-line limit.
    argfile = WORK / "launch.args"
    argfile.write_text("\n".join(json.dumps(arg) for arg in cmd[1:]), encoding="utf-8")
    console = WORK / "console.log"
    with console.open("w") as output:
        proc = subprocess.Popen([cmd[0], "@" + str(argfile)], cwd=GAME, stdout=output, stderr=subprocess.STDOUT)
        try:
            if control:
                check_control(proc)
            elif proc.wait(timeout=900) != 0:
                raise RuntimeError(f"Client exited with {proc.returncode}")
        finally:
            if proc.poll() is None:
                proc.kill()
                proc.wait()
            print(console.read_text(errors="replace")[-6000:])
    if not control:
        if "AXIS PACK PASS stepped out" not in console.read_text(errors="replace"):
            raise RuntimeError("Driver did not complete")
        png = (GAME / "screenshots/axis-pause.png").read_bytes()
        if (int.from_bytes(png[16:20], "big"), int.from_bytes(png[20:24], "big")) != (854, 480):
            raise ValueError("Wrong pause screenshot size")


if __name__ == "__main__":
    main(sys.argv[1])
