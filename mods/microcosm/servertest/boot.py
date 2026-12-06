"""Boots a dedicated server with Microcosm, waits for it to finish loading, stops it, and checks what it made.

python3 boot.py <server dir> -- <launch command...>
Fails when the server does not come up, logs a mixin or mod loading failure, crashes, or makes a world that is not
Cubic (the level type left at its default must become Cubic).
"""
import gzip, os, subprocess, sys, threading, time

server = sys.argv[1]
launch = sys.argv[sys.argv.index("--") + 1:]
with open(os.path.join(server, "eula.txt"), "w") as f:
    f.write("eula=true\n")
with open(os.path.join(server, "server.properties"), "w") as f:
    f.write("online-mode=false\nview-distance=6\nsimulation-distance=4\nspawn-protection=0\n")

proc = subprocess.Popen(launch, cwd=server, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, bufsize=1)
lines = []
done = threading.Event()


def read():
    for line in proc.stdout:
        lines.append(line)
        sys.stdout.write(line)
        if "Done (" in line and "For help" in line:
            done.set()


threading.Thread(target=read, daemon=True).start()
ok = done.wait(900)
if ok:
    time.sleep(10)
    proc.stdin.write("stop\n")
    proc.stdin.flush()
try:
    code = proc.wait(300)
except subprocess.TimeoutExpired:
    proc.kill()
    code = -9
log = "".join(lines)
problems = []
if not ok:
    problems.append("the server never finished loading")
if code != 0:
    problems.append(f"the server exited with {code}")
for bad in ("Mixin apply failed", "InvalidInjectionException", "MixinApplyError", "Failed to load", "This crash report",
            "Encountered an unexpected exception", "Caused by: java.lang.NoClassDefFoundError", "ModLoadingException"):
    if bad in log:
        problems.append(f"the log has {bad!r}")
level = os.path.join(server, "world", "level.dat")
if os.path.exists(level):
    with gzip.open(level, "rb") as f:
        data = f.read()
    if b"chunks3" not in data:
        problems.append("the new world is not Cubic (no chunks3 generator in level.dat)")
else:
    problems.append("no world was made")
if problems:
    print("::error::" + "; ".join(problems))
    sys.exit(1)
print("ok: the dedicated server booted with Microcosm, made a Cubic world and stopped cleanly")
