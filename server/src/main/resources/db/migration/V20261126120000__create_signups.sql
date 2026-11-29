-- Ro‘yxatdan o‘tgan foydalanuvchilar (EDUAI sign-ups)
CREATE TABLE signups (
  id          BIGSERIAL PRIMARY KEY,
  name        TEXT NOT NULL CHECK (char_length(name) BETWEEN 2 AND 100),
  email       TEXT NOT NULL UNIQUE CHECK (char_length(email) <= 254 AND email = lower(email)),
  phone       TEXT CHECK (phone IS NULL OR char_length(phone) <= 30),
  plan        TEXT NOT NULL DEFAULT 'free' CHECK (plan IN ('free', 'pro')),
  created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
