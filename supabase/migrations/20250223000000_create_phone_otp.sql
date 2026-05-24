-- Таблица для хранения кодов подтверждения по телефону (SMS.ru)
CREATE TABLE IF NOT EXISTS phone_otp (
  phone TEXT PRIMARY KEY,
  code TEXT NOT NULL,
  expires_at TIMESTAMPTZ NOT NULL,
  created_at TIMESTAMPTZ DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_phone_otp_expires ON phone_otp(expires_at);
