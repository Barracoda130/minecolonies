"""Runs a saved colony at full speed on a development build and keeps the logs of the run.

Needs build/sim/server-run.json in the checkout being tested. Create or refresh it with:
    gradlew --no-daemon -I <this folder>/dump-run.init.gradle dumpServerRun

Example:
    python run_sim.py --checkout D:/.../sim-harness --save D:/.../runs/sim/original --out D:/.../runs/sim/a --seed 1 --ticks 24000
"""
import argparse
import hashlib
import json
import os
import shutil
import subprocess
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent

# NeoForge starts from these as Java modules. Gradle adds these options too late for dump-run.init.gradle to see them.
MODULES = ("bootstraplauncher-", "securejarhandler-", "asm-", "JarJarFileSystems-")
MODULE_OPTIONS = ["--add-modules", "ALL-MODULE-PATH",
                  "--add-opens", "java.base/java.util.jar=cpw.mods.securejarhandler",
                  "--add-opens", "java.base/java.lang.invoke=cpw.mods.securejarhandler",
                  "--add-exports", "java.base/sun.security.util=cpw.mods.securejarhandler",
                  "--add-exports", "jdk.naming.dns/com.sun.jndi.dns=java.naming"]

PROPERTIES = """level-name=world
level-type=minecraft\\:flat
generator-settings={"layers"\\:[{"block"\\:"minecraft\\:bedrock","height"\\:1},{"block"\\:"minecraft\\:stone","height"\\:126},{"block"\\:"minecraft\\:grass_block","height"\\:1}],"biome"\\:"minecraft\\:plains"}
level-seed=1
generate-structures=false
online-mode=false
server-ip=127.0.0.1
server-port=%d
max-tick-time=-1
view-distance=4
simulation-distance=4
sync-chunk-writes=false
difficulty=easy
spawn-protection=0
"""


def run(command, **kwargs):
    result = subprocess.run(command, capture_output=True, text=True, **kwargs)
    if result.returncode:
        sys.exit("FAILED: %s\n%s%s" % (command[0], result.stdout[-4000:], result.stderr[-4000:]))


def build_harness(launch, target):
    """Compiles the agent, its hooks and the test mod against the classes of the checkout."""
    javac = str(Path(launch["java"]).with_name("javac.exe" if os.name == "nt" else "javac"))
    jar = str(Path(launch["java"]).with_name("jar.exe" if os.name == "nt" else "jar"))
    shutil.rmtree(target, ignore_errors=True)
    for part in ("hooks", "agent", "mod"):
        (target / part).mkdir(parents=True)
    classpath = list(launch["classpath"])
    for folders in launch["env"].get("MOD_CLASSES", "").split(os.pathsep):
        if "%%" in folders:
            classpath.append(folders.split("%%", 1)[1])
    argfile = target / "classpath.txt"

    def compile_part(part, extra_classpath, options=()):
        sources = [str(p) for p in (HERE / "src" / part).rglob("*.java")]
        argfile.write_text('-cp "%s"' % os.pathsep.join(extra_classpath).replace("\\", "/"), encoding="utf-8")
        run([javac, "-nowarn", "-proc:none", "-encoding", "UTF-8", *options, "@" + str(argfile), "-d", str(target / part), *sources])

    compile_part("hooks", ["."])
    compile_part("agent", [str(target / "hooks")], ["--add-exports", "java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED"])
    compile_part("mod", [str(target / "hooks"), *classpath])
    shutil.copytree(HERE / "src/mod/META-INF", target / "mod/META-INF")
    manifest = target / "manifest.txt"
    manifest.write_text("Premain-Class: simagent.Agent\nBoot-Class-Path: sim-hooks.jar\n")
    run([jar, "--create", "--file", str(target / "sim-hooks.jar"), "-C", str(target / "hooks"), "."])
    run([jar, "--create", "--file", str(target / "sim-agent.jar"), "--manifest", str(manifest), "-C", str(target / "agent"), "."])
    run([jar, "--create", "--file", str(target / "simharness.jar"), "-C", str(target / "mod"), "."])


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--checkout", type=Path, required=True)
    parser.add_argument("--save", type=Path, required=True)
    parser.add_argument("--out", type=Path, required=True, help="new folder for this run")
    parser.add_argument("--eula", type=Path, required=True, help="eula.txt that you have already accepted")
    parser.add_argument("--seed", type=int, default=1)
    parser.add_argument("--ticks", type=int, default=24000)
    parser.add_argument("--chunks", default="0,-15,25,14", help="minX,minZ,maxX,maxZ in chunks")
    parser.add_argument("--memory", default="2500M")
    parser.add_argument("--port", type=int, default=25611)
    parser.add_argument("--timeout", type=int, default=1200, help="seconds before the run is stopped")
    parser.add_argument("--threaded-paths", action="store_true", help="keep path searches on their own thread")
    parser.add_argument("--jvm", action="append", default=[], help="extra JVM option")
    options = parser.parse_args()

    launch = json.loads((options.checkout / "build/sim/server-run.json").read_text(encoding="utf-8"))
    out = options.out.resolve()
    if (out.parent / "PAUSE").exists():
        sys.exit("Paused: delete %s to continue" % (out.parent / "PAUSE"))
    if out.exists():
        sys.exit("%s already exists, choose a new folder" % out)
    game = out / "game"
    world = game / "world"
    (game / "mods").mkdir(parents=True)
    build_harness(launch, out / "harness")
    shutil.copy(out / "harness/simharness.jar", game / "mods")

    # Only the regions and the recipe data. The colony itself is loaded by the harness once the world is ready.
    shutil.copytree(options.save / "region", world / "region")
    (world / "minecolonies").mkdir()
    shutil.copy(options.save / "minecolonies/colonies.dat", world / "minecolonies")
    colony = options.save / "minecolonies/minecraft/overworld/colony1.dat"
    shutil.copy(options.eula, game / "eula.txt")
    (game / "server.properties").write_text(PROPERTIES % options.port, encoding="utf-8")

    digest = hashlib.sha256()
    for file in sorted(p for p in options.save.rglob("*") if p.is_file()):
        digest.update(file.read_bytes())
    commit = subprocess.run(["git", "-C", str(options.checkout), "rev-parse", "HEAD"], capture_output=True, text=True).stdout.strip()
    info = {"commit": commit, "seed": options.seed, "ticks": options.ticks, "chunks": options.chunks, "threadedPaths": options.threaded_paths,
            "memory": options.memory, "jvm": options.jvm, "saveSha256": digest.hexdigest(), "started": time.strftime("%Y-%m-%d %H:%M:%S")}
    (out / "run.json").write_text(json.dumps(info, indent=2))

    jvm = [a for a in launch["jvmArgs"] if not a.startswith(("-Xmx", "-Xms"))]
    jvm += ["-p", os.pathsep.join(c for c in launch["classpath"] if Path(c).name.startswith(MODULES)), *MODULE_OPTIONS]
    jvm += ["-Xmx" + options.memory, "-javaagent:" + str(out / "harness/sim-agent.jar"),
            "--add-exports=java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED", "--add-opens=java.base/java.util=ALL-UNNAMED",
            "-Dsim.out=" + str(out), "-Dsim.seed=%d" % options.seed, "-Dsim.ticks=%d" % options.ticks, "-Dsim.chunks=" + options.chunks,
            "-Dsim.colony=" + str(colony.resolve()), "-Dsim.baseMillis=1766241833840",
            "-Dsim.threadedPaths=%s" % str(options.threaded_paths).lower(), *options.jvm]
    args = [a for a in launch["args"] if a not in ("nogui", "--nogui")]
    argfile = out / "java-args.txt"
    lines = [*jvm, "-cp", os.pathsep.join(launch["classpath"]), launch["mainClass"], *args, "--nogui"]
    argfile.write_text("\n".join('"%s"' % line.replace("\\", "\\\\").replace('"', '\\"') for line in lines), encoding="utf-8")

    start = time.time()
    with open(out / "console.log", "wb") as console:
        process = subprocess.Popen([launch["java"], "@" + str(argfile)], cwd=game, env={**os.environ, **launch["env"]},
                                   stdin=subprocess.DEVNULL, stdout=console, stderr=subprocess.STDOUT)
        try:
            code = process.wait(options.timeout)
        except subprocess.TimeoutExpired:
            process.kill()
            process.wait()
            code = "timeout"
    result_file = out / "result.json"
    result = json.loads(result_file.read_text(encoding="utf-8")) if result_file.exists() else {"result": "no result written"}
    if b"SIM-AGENT FAILED" in (out / "console.log").read_bytes():
        result["result"] = "failed: the agent could not change every class, see console.log"
    info.update(exitCode=code, wallSeconds=round(time.time() - start, 1), result=result["result"], averageTps=result.get("averageTps"))
    (out / "run.json").write_text(json.dumps(info, indent=2))
    print(json.dumps(info, indent=2))
    if code != 0 or result["result"] != "completed":
        sys.exit(1)


if __name__ == "__main__":
    main()
