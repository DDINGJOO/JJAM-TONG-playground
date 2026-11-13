#!/usr/bin/env python3
"""Bounded, destructive ONLY to this project's own Redis/Kafka process state.
No volume deletion; stopped dependencies are restored in finally blocks.
"""
import argparse, datetime, hashlib, json, subprocess, time, urllib.error, urllib.request, zipfile
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
API="http://127.0.0.1:28180"; WORKER="http://127.0.0.1:28181"
RESULTS=[]

def compose(*args, capture=False):
    return subprocess.run(["docker","compose","--project-name","jjamtong-sandbox",*args],cwd=ROOT,check=True,text=True,capture_output=capture,timeout=240)

def request(path,method="GET",body=None,base=API,timeout=10):
    data=None if body is None else json.dumps(body).encode()
    req=urllib.request.Request(base+path,data=data,method=method,headers={"Content-Type":"application/json"})
    try:
        with urllib.request.urlopen(req,timeout=timeout) as r:
            raw=r.read(); return r.status,dict(r.headers),json.loads(raw) if raw else None
    except urllib.error.HTTPError as e:
        raw=e.read();return e.code,dict(e.headers),json.loads(raw) if raw else None

def wait_for(fn,seconds=90):
    end=time.monotonic()+seconds;last=None
    while time.monotonic()<end:
        try:
            value=fn()
            if value:return value
        except (OSError,subprocess.SubprocessError,AssertionError) as e:last=str(e)
        time.sleep(0.5)
    raise AssertionError("condition timed out: "+str(last))

def check(name,fn):
    start=time.monotonic();detail=fn()
    RESULTS.append({"scenario":name,"passed":True,"seconds":round(time.monotonic()-start,3),"detail":detail})
    print("PASS",name,flush=True)

def create(title="synthetic-title"):
    status,_,body=request("/posts","POST",{"title":title,"content":"Synthetic integration data only"})
    assert status==201,(status,body)
    return body

def activities(post_id):
    s,_,body=request("/activities/"+post_id,base=WORKER);assert s==200;return body

def ready(base=API):
    s,_,b=request("/actuator/health/readiness",base=base);return s==200 and b["status"]=="UP"

def parse_consumer_offsets(output):
    """A dash is unavailable metadata, not a numeric zero."""
    lines=[line.split() for line in output.splitlines() if line.startswith("activity-projection-v1") and "board.events" in line]
    def number(value):
        return None if value=="-" else int(value)
    return {int(x[2]): {"current":number(x[3]), "end":number(x[4]), "lag":number(x[5])} for x in lines if len(x)>5}

def consumer_offsets():
    output=compose("exec","-T","kafka","/opt/kafka/bin/kafka-consumer-groups.sh","--bootstrap-server","localhost:9092","--describe","--group","activity-projection-v1",capture=True).stdout
    return parse_consumer_offsets(output)

def offsets_caught_up(offsets):
    def complete(row):
        if row["end"]==0 and row["current"] in (None,0) and row["lag"] in (None,0):
            return True  # Explicitly empty log; there is no event to acknowledge.
        return (row["current"] is not None and row["end"] is not None
                and row["current"]==row["end"] and row["lag"]==0)
    return bool(offsets) and all(complete(row) for row in offsets.values())

def caught_up():
    return offsets_caught_up(consumer_offsets())

def verify_parser_fixtures():
    unused=parse_consumer_offsets("activity-projection-v1 board.events 0 - 0 - consumer host client")
    first_record=parse_consumer_offsets("activity-projection-v1 board.events 0 - 1 - consumer host client")
    committed=parse_consumer_offsets("activity-projection-v1 board.events 0 1 1 0 consumer host client")
    assert unused=={0:{"current":None,"end":0,"lag":None}} and offsets_caught_up(unused)
    assert first_record=={0:{"current":None,"end":1,"lag":None}} and not offsets_caught_up(first_record)
    assert committed=={0:{"current":1,"end":1,"lag":0}} and offsets_caught_up(committed)
    assert not offsets_caught_up({0:{"current":1,"end":2,"lag":1}})
    assert not offsets_caught_up({0:{"current":None,"end":None,"lag":None}})
    return {"unused_empty_partition":True,"first_record_uncommitted_unknown_preserved":True,"normal_committed_partition":True}

def postgres_admin(sql):
    return compose("exec","-T","postgres","psql","-U","lab","-d","postgres","-v","ON_ERROR_STOP=1","-c",sql,capture=True)

def verify_artifact(directory, identity):
    """Cross-check final JAR bytes, embedded build ID and external identity."""
    jar=directory/(identity["module"]+".jar")
    assert hashlib.sha256(jar.read_bytes()).hexdigest()==identity["artifactSha256"],"Artifact hash differs"
    sidecar=dict(line.split("=",1) for line in (directory/(identity["module"]+".properties")).read_text().splitlines() if line)
    for field in ("repository","revision","build","module","artifactSha256","sourceState"):
        assert sidecar.get(field)==identity[field],"Sidecar differs: "+field
    with zipfile.ZipFile(jar) as archive:
        manifest=archive.read("META-INF/MANIFEST.MF").decode("utf-8")
    main=manifest.replace("\r\n","\n").replace("\n ","").split("\n\n",1)[0]
    attributes=dict(line.split(": ",1) for line in main.splitlines() if ": " in line)
    assert attributes.get("JJAM-Build-Id")==identity["build"],"Embedded manifest build ID differs"

def main():
    parser=argparse.ArgumentParser();parser.add_argument("--no-start",action="store_true");parser.add_argument("--check-parser",action="store_true");args=parser.parse_args()
    parser_fixtures=verify_parser_fixtures()
    if args.check_parser:
        print(json.dumps(parser_fixtures,indent=2));return
    local=ROOT/".local";local.mkdir(exist_ok=True)
    baseline=subprocess.run(["docker","ps","--format","{{.ID}} {{.Names}}"],check=True,text=True,capture_output=True).stdout.splitlines()
    unrelated={line for line in baseline if "jjamtong-sandbox" not in line}
    if not args.no_start:compose("up","-d","--build")
    wait_for(lambda:ready() and ready(WORKER),150)
    state={}
    def normal():
        post=create();state["post"]=post
        s,h,b=request("/posts/"+post["id"]);assert s==200 and b==post
        s,h,b=request("/posts/"+post["id"]);assert s==200 and b==post and h.get("X-Cache")=="HIT",h
        event=wait_for(lambda:activities(post["id"]));assert len(event)==1 and event[0]["action"]=="CREATED"
        return {"cache":"HIT","projection_count":len(event)}
    check("create-read-cache-and-async-projection",normal)
    def cache_failure():
        compose("stop","redis")
        try:
            s,h,b=request("/posts/"+state["post"]["id"])
            assert s==200 and b==state["post"] and h.get("X-Cache")=="FALLBACK",(s,h,b)
            assert ready()
            return {"cache":"FALLBACK","readiness":"UP","response_preserved":True}
        finally:compose("start","redis")
    check("redis-outage-database-fallback",cache_failure)
    def broker_failure():
        compose("stop","kafka")
        try:
            post=create("synthetic-broker-outage");state["outage_post"]=post
            s,_,outbox=request("/_test/outbox/"+post["id"])
            assert s==200 and len(outbox)==1 and outbox[0]["published"] is False,outbox
            assert activities(post["id"])==[]
            assert ready()
            state["event_id"]=outbox[0]["event_id"]
        finally:compose("start","kafka")
        seen=wait_for(lambda:activities(post["id"]),120)
        assert len(seen)==1 and seen[0]["event_id"]==state["event_id"],seen
        wait_for(lambda:request("/_test/outbox/"+post["id"])[2][0]["published"])
        return {"persisted_while_down":True,"eventually_projected":True,"projection_count":1}
    check("kafka-outage-outbox-and-recovery",broker_failure)
    def duplicate():
        assert wait_for(caught_up)
        before=activities(state["outage_post"]["id"])
        s,_,body=request("/_test/replay/"+state["event_id"],"POST")
        assert s==200 and body["replayed"]==state["event_id"]
        wait_for(caught_up)
        after=activities(state["outage_post"]["id"])
        assert before==after and len(after)==1,(before,after)
        return {"event_id_replayed":True,"consumer_lag_zero":True,"projection_count":len(after)}
    check("duplicate-event-no-duplicate-effect",duplicate)
    def consumer_database_failure():
        assert wait_for(caught_up)
        baseline=consumer_offsets()
        assert request("/_test/consumer/reset","POST",base=WORKER)[0]==200
        try:
            postgres_admin("ALTER DATABASE activity ALLOW_CONNECTIONS false")
            postgres_admin("SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname='activity'")
            post=create("synthetic-consumer-database-outage")
            wait_for(lambda:request("/_test/outbox/"+post["id"])[2][0]["published"])
            status,_,_=request("/activities/"+post["id"],base=WORKER)
            assert status==500,status
            def twelve_failures():
                code,_,body=request("/_test/consumer",base=WORKER)
                assert code==200
                return body["maxDeliveryAttempt"] if body["maxDeliveryAttempt"]>=12 else None
            attempts=wait_for(twelve_failures,90)
            blocked=consumer_offsets()
            affected=[partition for partition,x in blocked.items() if x["end"]>baseline[partition]["end"]]
            assert affected,blocked
            assert all(blocked[p]["current"]==baseline[p]["current"] and (blocked[p]["lag"] is None or blocked[p]["lag"]>=1) for p in affected),(baseline,blocked)
        finally:
            postgres_admin("ALTER DATABASE activity ALLOW_CONNECTIONS true")
        projected=wait_for(lambda:activities(post["id"]),90)
        assert len(projected)==1,projected
        assert wait_for(caught_up)
        return {"activity_db_connections_disabled":True,"activity_http_status_while_blocked":status,"failed_delivery_attempts":attempts,"lag_during_outage":{str(p):blocked[p]["lag"] for p in affected},"published_outbox_retained_consumer_offset":True,"projection_count_after_recovery":len(projected)}
    check("consumer-database-outage-retains-offset-and-recovers",consumer_database_failure)
    def delay():
        s,_,_=request("/_test/faults","POST",{"delayMillis":1000,"failNextWrite":False});assert s==200
        try:
            t=time.monotonic();s,_,post=request("/posts/"+state["post"]["id"]+"?fresh=true");elapsed=time.monotonic()-t
            assert s==200 and post==state["post"] and elapsed>=0.9,(s,elapsed,post)
            return {"elapsed_seconds":round(elapsed,3),"response_preserved":True}
        finally:request("/_test/faults","POST",{"delayMillis":0,"failNextWrite":False})
    check("real-database-read-delay-preserves-result",delay)
    def transaction_error():
        before=request("/_test/stats")[2]
        request("/_test/faults","POST",{"delayMillis":0,"failNextWrite":True})
        status,_,_=request("/posts","POST",{"title":"synthetic-rollback","content":"Must not persist"})
        assert status==500,status
        after=request("/_test/stats")[2]
        assert before["posts"]==after["posts"] and before["outbox"]==after["outbox"],(before,after)
        assert ready();post=create("synthetic-after-rollback")
        wait_for(lambda:activities(post["id"]))
        return {"failed_status":status,"post_and_outbox_rolled_back":True,"next_write_succeeded":True}
    check("database-error-rolls-back-post-and-outbox",transaction_error)
    def crud():
        post=create("synthetic-update-delete");path="/posts/"+post["id"]
        assert request(path)[0]==200
        s,_,updated=request(path,"PUT",{"title":"updated synthetic title","content":"updated synthetic content"});assert s==200
        s,_,found=request(path);assert s==200 and found==updated
        assert request(path,"DELETE")[0]==204
        assert request(path)[0]==404
        events=wait_for(lambda: activities(post["id"]) if len(activities(post["id"]))==3 else None)
        assert {e["action"] for e in events}=={"CREATED","UPDATED","DELETED"}
        return {"update_visible":True,"delete_not_found":True,"activity_actions":3}
    check("update-delete-cache-and-projection",crud)
    def evidence():
        report=json.loads((local/"build-results.json").read_text());artifacts=report["artifacts"]
        for identity in artifacts:
            verify_artifact(local/"artifacts"/identity["build"],identity)
        for base,module in ((API,"board-api"),(WORKER,"activity-worker")):
            s,_,b=request("/evidence/build",base=base)
            assert s==200 and b["artifactDigestVerified"] is True and b["analysisLinkStatus"]=="UNRESOLVED",b
            running=b["build"]
            artifact=local/"artifacts"/running["build"]/(module+".jar")
            assert running["artifactSha256"]==hashlib.sha256(artifact.read_bytes()).hexdigest()
            assert b["automaticMethodAnalysis"] is False and b["runtimeMethodTracing"] is False
        for module in ("board-api","activity-worker"):
            variants=[a for a in artifacts if a["module"]==module]
            assert len({a["build"] for a in variants})>=2,"Build both sandbox-b1 and sandbox-b2 first"
            assert len({a["artifactSha256"] for a in variants})>=2
        return {"services":2,"distinct_builds":2,"digests_verified":True,"archive_manifests_verified":True,"sidecars_verified":True,"analysis_link":"UNRESOLVED"}
    check("deployed-artifact-and-two-build-identities",evidence)
    after=subprocess.run(["docker","ps","--format","{{.ID}} {{.Names}}"],check=True,text=True,capture_output=True).stdout.splitlines()
    assert unrelated.issubset(set(after)),"An unrelated container changed/disappeared"
    versions={}
    for service in ("postgres","redis","kafka","board-api","activity-worker"):
        cid=compose("ps","-q",service,capture=True).stdout.strip()
        raw=subprocess.run(["docker","inspect",cid,"--format","{{json .Config.Image}} {{json .Image}}"],check=True,capture_output=True,text=True).stdout.strip()
        versions[service]=raw
    result={"recorded_at":datetime.datetime.now(datetime.timezone.utc).isoformat(),"passed":len(RESULTS),"parser_fixtures":parser_fixtures,"scenarios":RESULTS,"images":versions,"unrelated_containers_preserved":True,"limitations":["local synthetic target, not production workload","no real AWS RDS or Kubernetes execution","no automatic method analysis or runtime tracing","single outbox publisher; no multi-pod claiming validation","poison records retry without limit and stall consumer progress; no DLQ policy yet"]}
    (local/"verification-results.json").write_text(json.dumps(result,indent=2)+"\n")
    print(json.dumps(result,indent=2))

if __name__=="__main__":main()
