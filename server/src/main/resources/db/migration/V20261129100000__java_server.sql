-- Java server: uploaded files are kept in the database (Netlify Blobs is gone),
-- and the landing-page contact form is stored here (Netlify Forms is gone).
CREATE TABLE IF NOT EXISTS document_files (
  document_id BIGINT PRIMARY KEY REFERENCES documents (id) ON DELETE CASCADE,
  data        BYTEA NOT NULL
);

CREATE TABLE IF NOT EXISTS contact_messages (
  id         BIGSERIAL PRIMARY KEY,
  name       TEXT NOT NULL CHECK (char_length(name) BETWEEN 1 AND 80),
  contact    TEXT NOT NULL CHECK (char_length(contact) BETWEEN 1 AND 120),
  plan       TEXT,
  message    TEXT CHECK (message IS NULL OR char_length(message) <= 2000),
  ip         TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS contact_messages_created_idx ON contact_messages (created_at);

-- Sessions are now looked up by a SHA-256 of the cookie token, never the token itself.
-- (Old Better Auth sessions simply stop matching; users sign in once more.)
