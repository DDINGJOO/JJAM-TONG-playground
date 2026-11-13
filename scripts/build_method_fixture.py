#!/usr/bin/env python3
"""Compile an isolated dependency-free fixture and preserve effective variant sources."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--java-home", type=Path, default=os.environ.get("JAVA_HOME"))
    parser.add_argument("--variant", choices=("A", "B"), required=True)
    parser.add_argument("--build-id")
    parser.add_argument("--output", type=Path, default=ROOT / ".local/method-fixture/artifacts")
    parser.add_argument("--allow-dirty", action="store_true", help="Initial local smoke only; final evidence requires clean source")
    parser.add_argument("--smoke", action="store_true", help="Run all ten business outcomes without any agent")
    args = parser.parse_args()
    build_id = args.build_id or "method-fixture-" + args.variant.lower()
    if not build_id or any(c not in "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_." for c in build_id):
        parser.error("Use a simple build ID")
    revision = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()
    dirty = bool(subprocess.check_output(["git", "status", "--porcelain"], cwd=ROOT, text=True).strip())
    if dirty and not args.allow_dirty:
        parser.error("Commit source before final builds; --allow-dirty is for initial smoke only")

    def tool(name):
        path = str(args.java_home / "bin" / name) if args.java_home else shutil.which(name)
        if not path or not Path(path).is_file(): parser.error(f"{name} missing; pass --java-home")
        return path

    javac, java, jar = (tool(name) for name in ("javac", "java", "jar"))

    def command(parts):
        result = subprocess.run(parts, check=True, text=True, capture_output=True)
        return (result.stdout + result.stderr).strip()

    destination = args.output.resolve() / build_id
    if destination.exists(): parser.error("Build destination exists; use a new build ID to preserve previous evidence")
    args.output.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="fixture-build-", dir=args.output) as temporary:
        work = Path(temporary)
        sources = work / "sources"
        classes = work / "classes"
        shutil.copytree(ROOT / "method-fixture/src/main/java", sources)
        overlay = ROOT / "method-fixture/variants" / args.variant
        if overlay.exists():
            for source in overlay.rglob("*.java"):
                relative = source.relative_to(overlay)
                (sources / relative).parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(source, sources / relative)
        source_files = [{"path": source.relative_to(sources).as_posix(), "sha256": sha256(source.read_bytes())}
                        for source in sorted(sources.rglob("*.java"))]
        source_digest = sha256(json.dumps(source_files, sort_keys=True, separators=(",", ":")).encode())
        classes.mkdir()
        command([javac, "--release", "17", "-Xlint:all", "-Werror", "-classpath", "", "-d", str(classes),
                 *[str(path) for path in sorted(sources.rglob("*.java"))]])
        (classes / "fixture-variant.txt").write_text(args.variant + "\n", encoding="ascii")
        manifest = work / "manifest.mf"
        manifest.write_text("Manifest-Version: 1.0\n" + f"JJAM-Build-Id: {build_id}\nJJAM-Fixture-Variant: {args.variant}\n"
                            + f"JJAM-Source-Digest: {source_digest}\n\n", encoding="ascii")
        artifact = work / "method-fixture.jar"
        command([jar, "--create", "--file", str(artifact), "--main-class", "fixture.board.Main", "--manifest", str(manifest),
                 "--date=2026-11-12T00:00:00Z", "-C", str(classes), "."])
        class_files = []
        with zipfile.ZipFile(artifact) as archive:
            for entry in sorted(name for name in archive.namelist() if name.endswith(".class")):
                content = archive.read(entry)
                major = int.from_bytes(content[6:8], "big")
                if major != 61: raise RuntimeError("Expected Java 17 class format")
                class_files.append({"path": entry, "majorVersion": major, "sha256": sha256(content)})
        identity = {
            "schemaVersion": 1, "repository": "https://github.com/DDINGJOO/JJAM-TONG-playground", "revision": revision,
            "sourceState": "dirty" if dirty else "clean", "variant": args.variant, "sourceDigest": source_digest,
            "sourceFiles": source_files, "build": build_id, "module": "method-fixture",
            "artifact": "method-fixture.jar", "artifactSha256": sha256(artifact.read_bytes()), "artifactBytes": artifact.stat().st_size,
            "compilerRelease": 17, "compiler": command([javac, "-version"]), "buildJava": command([java, "-version"]),
            "classFiles": class_files, "externalRuntimeDependencies": [], "automaticMethodInstrumentationInFixture": False,
        }
        (work / "identity.json").write_text(json.dumps(identity, indent=2) + "\n")
        if args.smoke:
            oracle = json.loads((ROOT / "method-fixture/oracle.json").read_text())
            outcomes = []
            for scenario, expected in oracle["variants"][args.variant]["scenarios"].items():
                observed = json.loads(command([java, "-jar", str(artifact), "--scenario", scenario]))
                for key, value in expected["expectedOutcome"].items():
                    if observed[key] != value: raise RuntimeError(f"Business outcome differs: {scenario}, {key}")
                if observed["variant"] != args.variant: raise RuntimeError("Variant resource differs")
                outcomes.append(observed)
            (work / "smoke-results.json").write_text(json.dumps({"java": command([java, "-version"]), "withoutAgent": True,
                                                               "passed": len(outcomes), "outcomes": outcomes}, indent=2) + "\n")
        # Publish one complete build directory. Never reuse earlier artifact/source evidence.
        shutil.move(str(work), destination)
        print(json.dumps({"build": build_id, "variant": args.variant, "revision": revision,
                          "sourceState": identity["sourceState"], "artifactSha256": identity["artifactSha256"],
                          "sourceDigest": source_digest, "classFiles": len(class_files),
                          "smokeScenarios": len(outcomes) if args.smoke else 0}, indent=2))


if __name__ == "__main__": main()
