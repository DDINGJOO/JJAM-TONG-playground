# Pure Java method-observation fixture

This standalone target has no external runtime dependencies and does not modify the running board/activity/execution applications. `JdbcRepository` and `CachedRepository` are named deterministic dispatch fixtures: they do not access JDBC or Redis. Real infrastructure tests remain in the separate MSA target.

Compile with an explicitly selected JDK 17 or newer. Final identity builds require a clean repository. Use distinct build IDs to preserve each source/artifact snapshot:

```sh
python3 scripts/build_method_fixture.py --java-home /path/to/jdk17 --variant A --build-id method-a --smoke
python3 scripts/build_method_fixture.py --java-home /path/to/jdk17 --variant B --build-id method-b --smoke
java -jar .local/method-fixture/artifacts/method-a/method-fixture.jar --scenario normal
java -jar .local/method-fixture/artifacts/method-a/method-fixture.jar --scenario recursive --iterations 2
```

For uncommitted initial smoke builds, pass `--allow-dirty` and a separate `--output` directory. Those reports explicitly record dirty source and must not substitute for final clean-source evidence. Build output includes `sources/`, `classes/`, the final JAR and external `identity.json`; no final artifact hash is embedded recursively in the artifact. Compiler release is 17 and each class-file major version is checked to be 61.

The CLI accepts `--scenario normal|denied|overload|jdbc|cache|reflection|async|recursive|error|excluded`, optional `--iterations 1..10000`, `--warmup 0..1000`, and `--reflection-class`/`--reflection-method` for the reflection scenario. Each measured iteration emits exactly one JSON `BUSINESS_OUTCOME` line with `elapsedNanos` around the controller call and expected exception handling. Warmup iterations run first in the same JVM without output or elapsed-time measurement. A separately attached agent may still export warmup spans, so runners must distinguish those from measured observations. Result values are fixed business-result codes, not an observability argument/return-value capture facility. Compare business fields separately from elapsed-time samples.

`oracle.json` is a hand-authored expectation independent of static-analysis and trace output. It describes method descriptors, actual parent relationships, dispatch candidates, forbidden sibling-to-sibling edges, unexecuted methods, and unsupported or unresolved boundaries. Assertions about method spans apply only when the agent's method instrumentation has explicitly selected those methods. A default agent is not assumed to trace every method.

- `normal`/`jdbc`: `Controller.scenario → Service.list`; `Service.list → validate` and `Service.list → JdbcRepository.find(String)` are siblings. The validation method does not call the repository.
- `denied`: private validation throws and no repository method runs.
- `overload`/`cache`: distinguish JVM descriptors and the implementation that actually ran from other possible interface targets.
- `reflection`: the target class/method come from CLI. Runtime may observe the resolved invocation; static evidence must preserve the unresolved reflection boundary.
- `async`: a named `AsyncLookup.run` executes in a standard executor. Agent-provided executor context propagation is tested separately; this code does not declare a manual span/context bridge.
- `recursive`/`error`: repeated invocation instances and an expected exception must preserve business results with or without an agent.
- `excluded`: a source-known call crosses to `fixture.external`, outside the selected runtime include package. A native declaration has no Java body and deliberately produces a handled `UnsatisfiedLinkError`.

Variant B overlays the actual `Service.java` source and renames `validate` to `validateV2`. Each build stores its effective source snapshot and source digest. Both variants are inputs managed by one repository revision; they are not different Git commits. Analysis/runtime joins must use the corresponding source snapshot and final artifact identity. The old method must be absent in B and the new method absent in A.

The fixture itself includes no tracing API, instrumentation annotations, exporters, or agent. Attaching a separately selected agent is a runner responsibility; no argument or return-value capture is required.
