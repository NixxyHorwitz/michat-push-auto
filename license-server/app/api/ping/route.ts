import { NextResponse } from "next/server";
import { sql } from "@/lib/db";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

let tableReady = false;
async function ensureTable() {
  if (tableReady) return;
  await sql`CREATE TABLE IF NOT EXISTS installs (
    device_id       TEXT PRIMARY KEY,
    device_name     TEXT,
    android_version TEXT,
    app_version     TEXT,
    license_key     TEXT,
    first_seen      TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_seen       TIMESTAMPTZ NOT NULL DEFAULT now(),
    open_count      INTEGER NOT NULL DEFAULT 1
  )`;
  tableReady = true;
}

const clip = (v: unknown, n: number) => (typeof v === "string" ? v.trim().slice(0, n) : "") || null;

/**
 * POST { deviceId, deviceName?, androidVersion?, appVersion?, key? }
 * Dipanggil app tiap kali dibuka (tanpa perlu key) → catat HP mana saja yang sudah install.
 * Tidak mengirim isi chat / data pribadi: hanya ID perangkat, model, versi Android & versi app.
 */
export async function POST(req: Request) {
  try {
    const body = await req.json().catch(() => ({}));
    const deviceId = clip(body.deviceId, 64);
    if (!deviceId) return NextResponse.json({ ok: false, error: "deviceId wajib" }, { status: 400 });
    await ensureTable();
    await sql`
      INSERT INTO installs (device_id, device_name, android_version, app_version, license_key)
      VALUES (${deviceId}, ${clip(body.deviceName, 80)}, ${clip(body.androidVersion, 20)},
              ${clip(body.appVersion, 20)}, ${clip(body.key, 40)})
      ON CONFLICT (device_id) DO UPDATE SET
        device_name     = COALESCE(EXCLUDED.device_name, installs.device_name),
        android_version = COALESCE(EXCLUDED.android_version, installs.android_version),
        app_version     = COALESCE(EXCLUDED.app_version, installs.app_version),
        license_key     = COALESCE(EXCLUDED.license_key, installs.license_key),
        last_seen       = now(),
        open_count      = installs.open_count + 1`;
    return NextResponse.json({ ok: true });
  } catch (e) {
    console.error("ping error", e);
    return NextResponse.json({ ok: false }, { status: 500 });
  }
}
