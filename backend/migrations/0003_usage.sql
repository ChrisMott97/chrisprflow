CREATE TABLE usage (
  id             TEXT PRIMARY KEY,
  created_at     TEXT NOT NULL,
  caller         TEXT NOT NULL,
  client         TEXT NOT NULL,
  audio_seconds  REAL NOT NULL,
  billed_seconds INTEGER NOT NULL,
  input_tokens   INTEGER NOT NULL,
  output_tokens  INTEGER NOT NULL,
  cleaned        INTEGER NOT NULL
);
CREATE INDEX usage_created_at ON usage (created_at);
