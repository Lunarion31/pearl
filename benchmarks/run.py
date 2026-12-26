"""Run the three isolated client benchmarks sequentially on Apple Silicon."""
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys
import time
import urllib.request

from report import summarize

ROOT = Path(__file__).resolve().parents[1]
SODIUM = "https://cdn.modrinth.com/data/AANobbMI/versions/Q5eO2uNw/sodium-fabric-0.9.4%2Bmc26.4.jar"
DIGEST = "e4dea8840af5397584f0b665b6acc551ce0170e41f47428b11f18755269203c7ab3133d89e171ea28af14dfdad279e328252246e7d1d137315e258df6cb3f391"
OPTIONS = """version:5141
onboardAccessibility:false
enableVsync:false
preferredGraphicsBackend:"default"
graphicsPreset:"fancy"
fullscreen:false
maxFps:260
inactivityFpsLimit:"minimized"
pauseOnLostFocus:false
soundCategory_master:0.0
renderDistance:16
simulationDistance:12
tutorialStep:none
mipmapLevels:4
improvedTransparency:false
improvedFog:true
"""


def prepare(variant):
    profile = ROOT / "run" / ("bench-" + variant)
    mods = profile / "mods"
    mods.mkdir(exist_ok=True, parents=True)
    if variant == "sodium":
        jar = mods / "sodium.jar"
        content = jar.read_bytes() if jar.exists() else urllib.request.urlopen(SODIUM, timeout=60).read()
        if hashlib.sha512(content).hexdigest() != DIGEST:
            raise RuntimeError("Unexpected Sodium binary")
        if not jar.exists():
            jar.write_bytes(content)
    unexpected = [p for p in mods.glob("*.jar") if variant != "sodium" or p.name != "sodium.jar"]
    if unexpected:
        raise RuntimeError(f"Extra mods in benchmark profile: {unexpected}")
    settings = profile / "options.txt"
    if not settings.exists():
        settings.write_text(OPTIONS)
    current = dict(line.split(":", 1) for line in settings.read_text().splitlines() if ":" in line)
    for line in OPTIONS.splitlines():
        key, value = line.split(":", 1)
        if current.get(key) != value:
            raise RuntimeError(f"{settings}: expected {line}")
    return profile


def main():
    out = ROOT / "run" / time.strftime("results-%Y%m%d-%H%M%S")
    out.mkdir(parents=True)
    inputs = []
    env = dict(os.environ)
    env.pop("MTL_DEBUG_LAYER", None)
    for variant in ("sodium", "vanilla", "metal"):
        profile = prepare(variant)
        print(f"Running {variant}. Keep the game focused. Logs in {out}", flush=True)
        log = out / (variant + ".log")
        with log.open("w") as stream:
            subprocess.run(["./gradlew", "runClient", "-Pbench=" + variant], cwd=ROOT, env=env,
                           stdout=stream, stderr=subprocess.STDOUT, check=True)
        if "ROUTE complete" not in log.read_text():
            raise RuntimeError(f"Interrupted {variant} route")
        dest = out / (variant + ".csv")
        shutil.copyfile(profile / "frames.csv", dest)
        for row in summarize(dest):
            if row[-1]:
                print(f"Warning: {row[-1]} unfocused frames in {variant} {row[1]}")
        inputs.append(dest)
    with (out / "summary.csv").open("w") as stream:
        subprocess.run([sys.executable, str(ROOT / "benchmarks/report.py"), *inputs],
                       check=True, stdout=stream)
    print((out / "summary.csv").read_text())


if __name__ == "__main__":
    main()
