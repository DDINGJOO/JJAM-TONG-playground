CREATE TABLE IF NOT EXISTS posts (id uuid PRIMARY KEY,title text NOT NULL,content text NOT NULL);
CREATE TABLE IF NOT EXISTS outbox (event_id uuid PRIMARY KEY,post_id uuid NOT NULL,payload text NOT NULL,published boolean NOT NULL DEFAULT false,attempts integer NOT NULL DEFAULT 0,created_at timestamptz NOT NULL DEFAULT now());
CREATE INDEX IF NOT EXISTS outbox_pending ON outbox(created_at) WHERE NOT published;
