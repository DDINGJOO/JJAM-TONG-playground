CREATE TABLE IF NOT EXISTS execution_probe_outbox (
  event_id uuid PRIMARY KEY,
  run_mode varchar(32) NOT NULL,
  traceparent varchar(55) NOT NULL,
  drop_header boolean NOT NULL,
  retry_failures integer NOT NULL,
  published boolean NOT NULL DEFAULT false,
  publish_attempts integer NOT NULL DEFAULT 0,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS execution_probe_pending ON execution_probe_outbox(run_mode,created_at) WHERE NOT published;
CREATE TABLE IF NOT EXISTS execution_probe_observations (
  observation_id bigserial PRIMARY KEY,
  event_id uuid NOT NULL,
  run_mode varchar(32) NOT NULL,
  stage varchar(64) NOT NULL,
  traceparent varchar(55),
  context_before varchar(55),
  context_after varchar(55),
  thread_name text NOT NULL,
  virtual boolean NOT NULL,
  build_id text NOT NULL,
  artifact_sha256 text NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE IF NOT EXISTS execution_probe_attempts (
  event_id uuid NOT NULL,
  run_mode varchar(32) NOT NULL,
  attempt_no integer NOT NULL,
  traceparent varchar(55),
  outcome varchar(32) NOT NULL,
  PRIMARY KEY(event_id,run_mode,attempt_no)
);
CREATE TABLE IF NOT EXISTS execution_probe_effects (
  event_id uuid NOT NULL,
  run_mode varchar(32) NOT NULL,
  applied_count integer NOT NULL DEFAULT 1,
  PRIMARY KEY(event_id,run_mode)
);
