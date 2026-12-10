"""Prepare the owner inputs for isolated Actions validation (#209)."""
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys

operation, destination = sys.argv[1:]
bundle = Path(destination)
revision = subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip()
if revision != os.environ["GITHUB_SHA"]:
    raise SystemExit("Checkout differs from the triggering commit")
repository = os.environ["GITHUB_REPOSITORY"]
run_id, attempt = os.environ["GITHUB_RUN_ID"], os.environ["GITHUB_RUN_ATTEMPT"]
if operation == "spec":
    path = bundle.parent / "owner-spec.json"
    data = {
        "repository": f"https://github.com/{repository}",
        "revision": revision, "build": f"gh-{run_id}-{attempt}", "wrapperVersion": "8.7",
        "modules": [{"id": "billing", "projectPath": ":billing", "sourceSets": ["api"]}],
    }
elif operation == "manifest":
    path = bundle / "manifest.json"
    data = {
        "schema": "jjamtong.github-gradle-source-evidence.v1",
        "repository": repository, "repositoryId": int(os.environ["GITHUB_REPOSITORY_ID"]),
        "workflow": ".github/workflows/gradle-source-validation.yml",
        "revision": revision, "runId": run_id, "runAttempt": attempt,
        "evidenceSha256": hashlib.sha256((bundle / "source-evidence.json").read_bytes()).hexdigest(),
    }
else:
    raise SystemExit("Unknown delivery operation")
with path.open("x", encoding="utf-8") as output:
    json.dump(data, output, sort_keys=True)
