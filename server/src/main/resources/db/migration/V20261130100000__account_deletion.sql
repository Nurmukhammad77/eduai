-- Self-service account deletion.
-- Payment records are kept for accounting (privacy policy, section 6), detached from the person.
ALTER TABLE payments ALTER COLUMN user_id DROP NOT NULL;
ALTER TABLE payments DROP CONSTRAINT IF EXISTS payments_user_id_fkey;
ALTER TABLE payments ADD CONSTRAINT payments_user_id_fkey
  FOREIGN KEY (user_id) REFERENCES "user" ("id") ON DELETE SET NULL;

-- AI-use rows stay (without the person) so the free-plan device limit cannot be
-- reset by deleting an account and signing up again.
ALTER TABLE ai_usage ALTER COLUMN user_id DROP NOT NULL;
ALTER TABLE ai_usage DROP CONSTRAINT IF EXISTS ai_usage_user_id_fkey;
ALTER TABLE ai_usage ADD CONSTRAINT ai_usage_user_id_fkey
  FOREIGN KEY (user_id) REFERENCES "user" ("id") ON DELETE SET NULL;
