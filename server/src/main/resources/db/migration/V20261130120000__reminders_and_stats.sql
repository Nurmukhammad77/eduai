-- Pro expiry reminder: remembers which end date the reminder email was sent for,
-- so each subscription period gets exactly one reminder.
ALTER TABLE user_plans ADD COLUMN IF NOT EXISTS reminder_sent_for TIMESTAMPTZ;

-- Page views per day and page (no personal data: no IP, no cookie, no user).
CREATE TABLE IF NOT EXISTS page_views (
  day   DATE NOT NULL,
  path  TEXT NOT NULL CHECK (char_length(path) <= 100),
  views INT  NOT NULL DEFAULT 0,
  PRIMARY KEY (day, path)
);
