#!/usr/bin/env python3
"""Build isolated manual execution probes; preserve the baseline target artifacts/results."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import time
import zipfile

ROOT = Path(__file__).resolve().parents[1]
MAVEN = "maven:3.9.9-eclipse-temurin-21@sha256:3a4ab3276a087bf276f79cae96b1af04f53731bec53fb2e651aca79e4b10211e"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--library", type=Path, required=True)
    parser.add_argument("--build-id", default="execution-probe-b1")
    args = parser.parse_args()
    if not args.library.is_file(): parser.error("Pass the previously built evidence-contract JAR")
    if not args.build_id or any(c not in "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_." for c in args.build_id):
        parser.error("Use a simple build ID")
    revision = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()
    if subprocess.check_output(["git", "status", "--porcelain"], cwd=ROOT, text=True).strip():
        parser.error("Commit the fixture source before producing final artifact identities")
    cache = ROOT / ".local"
    cache.mkdir(exist_ok=True)
    shutil.copy2(args.library, cache / "execution-evidence-contract.jar")

    def maven(*goals):
        subprocess.run(["docker", "run", "--rm", "--memory=1536m", "--cpus=2", "--user", f"{os.getuid()}:{os.getgid()}",
                        "-v", f"{ROOT}:/workspace", "-w", "/workspace", MAVEN, "mvn", "-B", "-ntp",
                        "-Duser.home=/tmp/maven-execution", "-Dmaven.repo.local=/workspace/.local/m2", *goals], cwd=ROOT, check=True)

    maven("org.apache.maven.plugins:maven-install-plugin:3.1.4:install-file", "-Dfile=.local/execution-evidence-contract.jar",
          "-DgroupId=io.jjamtong", "-DartifactId=evidence-contract", "-Dversion=0.1.0-SNAPSHOT", "-Dpackaging=jar", "-DgeneratePom=true")
    started = time.monotonic()
    maven("clean", "verify", "-pl", "execution-mvc,execution-netty", "-am", f"-Djjamtong.build-id={args.build_id}")
    artifacts = []
    destination = cache / "artifacts" / args.build_id
    destination.mkdir(parents=True, exist_ok=True)
    for module in ("execution-mvc", "execution-netty"):
        jar = destination / f"{module}.jar"
        shutil.copy2(ROOT / module / "target" / f"{module}-0.1.0-SNAPSHOT.jar", jar)
        identity = {"repository": "https://github.com/DDINGJOO/JJAM-TONG-playground", "revision": revision, "build": args.build_id, "module": module,
                    "artifactSha256": hashlib.sha256(jar.read_bytes()).hexdigest(), "sourceState": "clean"}
        (destination / f"{module}.properties").write_text("".join(f"{k}={v}\n" for k, v in identity.items()), encoding="utf-8")
        with zipfile.ZipFile(jar) as archive:
            dependencies = sorted(Path(name).name for name in archive.namelist() if name.startswith("BOOT-INF/lib/") and name.endswith(".jar"))
        artifacts.append({**identity, "bytes": jar.stat().st_size, "resolvedLibraries": dependencies})
    result = {"mavenImage": MAVEN, "buildSeconds": round(time.monotonic() - started, 3),
              "contractSha256": hashlib.sha256(args.library.read_bytes()).hexdigest(), "artifacts": artifacts,
              "manualContextProbe": True, "automaticMethodInstrumentation": False}
    (cache / "execution-build-results.json").write_text(json.dumps(result, indent=2) + "\n")
    print(json.dumps({"artifacts": [{k: a[k] for k in ("module", "artifactSha256", "revision")} for a in artifacts]}, indent=2))


if __name__ == "__main__": main()
