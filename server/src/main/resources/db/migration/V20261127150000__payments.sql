-- Pro access is valid until this moment (NULL or past = free plan)
ALTER TABLE user_plans ADD COLUMN pro_until TIMESTAMPTZ;

-- One row per Pro purchase attempt (Payme, Click or Uzum)
CREATE TABLE payments (
  id                   BIGSERIAL PRIMARY KEY,
  user_id              TEXT NOT NULL REFERENCES "user" ("id") ON DELETE CASCADE,
  provider             TEXT NOT NULL CHECK (provider IN ('payme', 'click', 'uzum')),
  amount               BIGINT NOT NULL CHECK (amount > 0),   -- in so'm
  days                 INT NOT NULL DEFAULT 30 CHECK (days > 0),
  status               TEXT NOT NULL DEFAULT 'created'
                         CHECK (status IN ('created', 'pending', 'paid', 'cancelled')),
  provider_txn_id      TEXT,     -- Payme transaction id / Click click_trans_id / Uzum orderId
  provider_state       INT,      -- Payme state: 1 created, 2 performed, -1 cancelled, -2 refunded
  provider_time        BIGINT,   -- Payme "time" from CreateTransaction (ms)
  provider_create_time BIGINT,   -- our create_time sent to Payme (ms)
  perform_time         BIGINT,
  cancel_time          BIGINT,
  cancel_reason        INT,
  created_at           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  paid_at              TIMESTAMPTZ
);
CREATE UNIQUE INDEX payments_provider_txn_idx ON payments (provider, provider_txn_id)
  WHERE provider_txn_id IS NOT NULL;
CREATE INDEX payments_user_idx ON payments (user_id, created_at);
