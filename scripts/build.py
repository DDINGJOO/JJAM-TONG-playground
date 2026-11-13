#!/usr/bin/env python3
"""Build two real service artifacts in an isolated container Maven cache."""
import argparse, hashlib, json, os, shutil, subprocess, time
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
MAVEN="maven:3.9.9-eclipse-temurin-21@sha256:3a4ab3276a087bf276f79cae96b1af04f53731bec53fb2e651aca79e4b10211e"

def command(args, **kwargs):
    return subprocess.run(args,cwd=ROOT,check=True,text=True,**kwargs)

def maven(*args):
    command(["docker","run","--rm","--memory=1536m","--cpus=2","--user",f"{os.getuid()}:{os.getgid()}","-v",f"{ROOT}:/workspace","-w","/workspace",MAVEN,"mvn","-B","-ntp","-Duser.home=/tmp/maven-task","-Dmaven.repo.local=/workspace/.local/m2",*args])

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("--library",type=Path,required=True)
    parser.add_argument("--build-id",action="append",dest="build_ids")
    args=parser.parse_args()
    if not args.library.is_file(): parser.error("Build the JJAM contract JAR before this target")
    cache=ROOT/".local";cache.mkdir(exist_ok=True)
    shutil.copy2(args.library,cache/"evidence-contract.jar")
    maven("org.apache.maven.plugins:maven-install-plugin:3.1.4:install-file","-Dfile=.local/evidence-contract.jar","-DgroupId=io.jjamtong","-DartifactId=evidence-contract","-Dversion=0.1.0-SNAPSHOT","-Dpackaging=jar","-DgeneratePom=true")
    revision=command(["git","rev-parse","HEAD"],capture_output=True).stdout.strip()
    dirty=bool(command(["git","status","--porcelain"],capture_output=True).stdout.strip())
    results=[]
    for build_id in args.build_ids or ["sandbox-b1","sandbox-b2"]:
        if not build_id or any(c not in "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_." for c in build_id): parser.error("Use a simple build ID")
        started=time.monotonic()
        maven("clean","verify",f"-Djjamtong.build-id={build_id}")
        dest=cache/"artifacts"/build_id;dest.mkdir(parents=True,exist_ok=True)
        for module in ("board-api","activity-worker"):
            source=ROOT/module/"target"/f"{module}-0.1.0-SNAPSHOT.jar"
            jar=dest/f"{module}.jar";shutil.copy2(source,jar)
            digest=hashlib.sha256(jar.read_bytes()).hexdigest()
            identity={"repository":"https://github.com/DDINGJOO/JJAM-TONG-playground","revision":revision,"build":build_id,"module":module,"artifactSha256":digest,"sourceState":"dirty" if dirty else "clean"}
            (dest/f"{module}.properties").write_text("".join(f"{k}={v}\n" for k,v in identity.items()),encoding="utf-8")
            results.append({**identity,"bytes":jar.stat().st_size,"build_seconds":round(time.monotonic()-started,3)})
    report={"maven_image":MAVEN,"contract_sha256":hashlib.sha256(args.library.read_bytes()).hexdigest(),"artifacts":results}
    (cache/"build-results.json").write_text(json.dumps(report,indent=2)+"\n")
    print(json.dumps(report,indent=2))

if __name__=="__main__":main()
