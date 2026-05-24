-- Таблица для хранения email-кодов подтверждения (OTP)
CREATE TABLE IF NOT EXISTS email_otp (
  email TEXT PRIMARY KEY,
  code TEXT NOT NULL,
  expires_at TIMESTAMPTZ NOT NULL,
  uid TEXT,
  created_at TIMESTAMPTZ DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_email_otp_expires ON email_otp(expires_at);

