CREATE TABLE IF NOT EXISTS processed_events (event_id uuid PRIMARY KEY);
CREATE TABLE IF NOT EXISTS activities (event_id uuid PRIMARY KEY,post_id uuid NOT NULL,action text NOT NULL,title text NOT NULL,origin_build text NOT NULL,occurred_at timestamptz NOT NULL);
CREATE INDEX IF NOT EXISTS activities_post ON activities(post_id);
