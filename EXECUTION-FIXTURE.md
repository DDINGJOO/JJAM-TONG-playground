# Manual execution-model fixture

This isolated local fixture compares MVC platform threads, MVC virtual threads, and Netty with a bounded blocking executor. It does not change the existing board/activity services. It is experimental test code, not a selected platform stack, automatic method tracing, a complete W3C parser, or an OTel implementation.

After committing the fixture source, build using the existing evidence-contract JAR:

```sh
python3 scripts/build_execution.py --library /path/to/evidence-contract.jar
docker compose -f compose.execution.yaml config --quiet
docker compose -f compose.execution.yaml up -d --build
```

The existing `jjamtong-sandbox` Kafka, Redis, and PostgreSQL must already be healthy. The three new HTTP listeners bind to loopback ports 28280, 28281, and 28282. Each has one CPU and 512 MiB memory. The test uses separate `execution_probe_*` tables in the board database, topic `execution.probe.v1`, and one consumer group per mode. It never changes the baseline tables or consumer group.

- `POST /probe/requests` accepts a controlled version-00 `traceparent` header and JSON `{ "delayMillis": 0, "retryFailures": 0, "dropHeader": false, "failAfterInsert": false, "eventId": null }`. Optional caller-supplied UUID `eventId` identifies client-timeout tests. Delays are 0..3000 ms; failures are 0..2. Success is 201 and includes event/context/thread evidence. HTTP does not wait for eventual Kafka processing.
- `GET /probe/events/{eventId}` returns outbox, manual observations, delivery attempts, and the idempotent effect. Stages are `request-ingress`, `request-work`, `request-clean`, `outbox-publish`, `publisher-clean`, `consumer-attempt`, `consumer-clean`. Attempt outcomes are `retryable-failure`, `applied`, and `duplicate`.
- `POST /probe/replay/{eventId}` publishes a duplicate using the stored original context.
- `GET /probe/runtime` returns exact build evidence, JDK, thread mode, admission counters, and DB pool state. Netty additionally reports its blocking executor's active/queue counts. `GET /probe/health` avoids JDBC and Redis and reports its execution thread.

The fixture copies one synthetic correlation carrier unchanged. It does not create real producer/consumer spans, new span IDs, or Span Links. `dropHeader=true` deliberately preserves the original outbox context while delivering no Kafka trace header. Consumer context stays null; the fixture never repairs it by querying the outbox. This is an expected negative control.

Blocking work has a four-request admission limit; the DB pool has two connections. Netty uses four platform workers with a four-task queue and returns 429 on work/queue rejection. This experiment does not infer DB/Kafka capacity from virtual-thread count. A client disconnect does not guarantee JDBC cancellation: record the remaining work and cleanup instead. A failure after INSERT returns 503 with the event ID; the outbox transaction must roll back. Retry inputs fail at most twice; the fixture handler retries at most three times. Exhausted records remain explicit failed attempts and are logged before the test recoverer advances; this is not a production DLQ policy.

The final build writes separate `.local/execution-build-results.json` and `.local/artifacts/execution-probe-b1/` files. Existing `.local/build-results.json` and baseline artifacts are preserved. Cleanup affects only the fixture containers:

```sh
docker compose -f compose.execution.yaml down
```
