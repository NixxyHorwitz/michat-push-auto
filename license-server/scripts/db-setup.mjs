// Membuat tabel lisensi + paket default di Neon. Aman dijalankan berulang.
// Pakai: npm run db:setup
import { neon } from "@neondatabase/serverless";

const sql = neon(process.env.DATABASE_URL);

await sql`
  CREATE TABLE IF NOT EXISTS plans (
    id          TEXT PRIMARY KEY,
    name        TEXT NOT NULL,
    features    JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
  )`;

await sql`
  CREATE TABLE IF NOT EXISTS license_keys (
    key           TEXT PRIMARY KEY,
    plan_id       TEXT NOT NULL REFERENCES plans(id),
    duration_days INTEGER,               -- NULL = permanen
    max_devices   INTEGER NOT NULL DEFAULT 1,
    status        TEXT NOT NULL DEFAULT 'active',  -- active | revoked
    note          TEXT,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    activated_at  TIMESTAMPTZ,           -- masa aktif dihitung sejak aktivasi pertama
    expires_at    TIMESTAMPTZ
  )`;

await sql`
  CREATE TABLE IF NOT EXISTS activations (
    key          TEXT NOT NULL REFERENCES license_keys(key) ON DELETE CASCADE,
    device_id    TEXT NOT NULL,
    device_name  TEXT,
    app_version  TEXT,
    first_seen   TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_seen    TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (key, device_id)
  )`;

// HP yang sudah install & buka app (dikirim app tanpa perlu key)
await sql`CREATE TABLE IF NOT EXISTS installs (
  device_id TEXT PRIMARY KEY, device_name TEXT, android_version TEXT, app_version TEXT, license_key TEXT,
  first_seen TIMESTAMPTZ NOT NULL DEFAULT now(), last_seen TIMESTAMPTZ NOT NULL DEFAULT now(),
  open_count INTEGER NOT NULL DEFAULT 1)`;

// Fitur per key (null = semua fitur kebuka). Status: active | revoked | locked
await sql`ALTER TABLE license_keys ADD COLUMN IF NOT EXISTS features JSONB`;

// Semua key membuka semua fitur; paket hanya dibedakan durasi. "full" dipakai untuk key baru.
const plans = [["full", "Full Akses", {}]];
for (const [id, name, features] of plans) {
  await sql`
    INSERT INTO plans (id, name, features) VALUES (${id}, ${name}, ${JSON.stringify(features)}::jsonb)
    ON CONFLICT (id) DO NOTHING`;
}

const rows = await sql`SELECT id, name, features FROM plans ORDER BY created_at`;
console.log("Tabel siap. Paket:", rows.map((r) => `${r.id}=${JSON.stringify(r.features)}`).join("  "));
