-- Protection of the free plan against account farming.
-- Each AI use remembers the browser (device cookie) and network it came from,
-- so free uses can be limited per device and per network, not only per account.
ALTER TABLE ai_usage ADD COLUMN IF NOT EXISTS free BOOLEAN NOT NULL DEFAULT false;
ALTER TABLE ai_usage ADD COLUMN IF NOT EXISTS unverified BOOLEAN NOT NULL DEFAULT false;
ALTER TABLE ai_usage ADD COLUMN IF NOT EXISTS device_id TEXT;
ALTER TABLE ai_usage ADD COLUMN IF NOT EXISTS ip TEXT;

CREATE INDEX IF NOT EXISTS ai_usage_free_device_idx ON ai_usage (device_id) WHERE free;
CREATE INDEX IF NOT EXISTS ai_usage_free_ip_idx ON ai_usage (ip, created_at) WHERE free;
CREATE INDEX IF NOT EXISTS ai_usage_free_created_idx ON ai_usage (created_at) WHERE free;

-- Better Auth rate limits stored in the database, so limits hold across all
-- serverless instances (in-memory counters reset with every new instance).
CREATE TABLE IF NOT EXISTS "rateLimit" (
  "id" TEXT PRIMARY KEY,
  "key" TEXT NOT NULL UNIQUE,
  "count" INTEGER NOT NULL,
  "lastRequest" BIGINT NOT NULL
);
