-- Test Generator: one row per finished test
CREATE TABLE quiz_results (
  id         BIGSERIAL PRIMARY KEY,
  user_id    TEXT NOT NULL REFERENCES "user" ("id") ON DELETE CASCADE,
  topic      TEXT NOT NULL CHECK (char_length(topic) BETWEEN 1 AND 200),
  score      INT  NOT NULL CHECK (score >= 0),
  total      INT  NOT NULL CHECK (total BETWEEN 1 AND 50 AND score <= total),
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX quiz_results_user_idx ON quiz_results (user_id, created_at);

-- Smart Flashcards: decks, cards with spaced-repetition state, and review history
CREATE TABLE decks (
  id         BIGSERIAL PRIMARY KEY,
  user_id    TEXT NOT NULL REFERENCES "user" ("id") ON DELETE CASCADE,
  title      TEXT NOT NULL CHECK (char_length(title) BETWEEN 1 AND 200),
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX decks_user_idx ON decks (user_id);

CREATE TABLE cards (
  id               BIGSERIAL PRIMARY KEY,
  deck_id          BIGINT NOT NULL REFERENCES decks (id) ON DELETE CASCADE,
  user_id          TEXT NOT NULL REFERENCES "user" ("id") ON DELETE CASCADE,
  front            TEXT NOT NULL,
  back             TEXT NOT NULL,
  interval_days    INT  NOT NULL DEFAULT 0,
  ease             REAL NOT NULL DEFAULT 2.5,
  reps             INT  NOT NULL DEFAULT 0,
  due_at           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  last_reviewed_at TIMESTAMPTZ,
  created_at       TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX cards_user_due_idx ON cards (user_id, due_at);
CREATE INDEX cards_deck_idx ON cards (deck_id);

CREATE TABLE card_reviews (
  id         BIGSERIAL PRIMARY KEY,
  card_id    BIGINT NOT NULL REFERENCES cards (id) ON DELETE CASCADE,
  user_id    TEXT NOT NULL REFERENCES "user" ("id") ON DELETE CASCADE,
  grade      TEXT NOT NULL CHECK (grade IN ('again', 'hard', 'good', 'easy')),
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX card_reviews_user_idx ON card_reviews (user_id, created_at);
