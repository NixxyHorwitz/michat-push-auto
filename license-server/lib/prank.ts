import { sql } from "@/lib/db";

let ready = false;
export async function ensurePrankTable() {
  if (ready) return;
  await sql`CREATE TABLE IF NOT EXISTS prank_hits (
    id         SERIAL PRIMARY KEY,
    name       TEXT NOT NULL,
    user_agent TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
  )`;
  ready = true;
}

export type PrankHit = { id: number; name: string; user_agent: string | null; created_at: string };

/** Tebak jenis HP/PC dari user agent, cukup buat label singkat. */
export function deviceFromUA(ua: string | null): string {
  if (!ua) return "Tidak diketahui";
  const android = ua.match(/Android [\d.]+;(?: [^;)]*;)*? ([^;)]+?)(?: Build|\))/);
  if (/iPhone/.test(ua)) return "iPhone";
  if (/iPad/.test(ua)) return "iPad";
  if (android) {
    const model = android[1].trim();
    return model && model !== "K" ? `Android · ${model}` : "Android";
  }
  if (/Windows/.test(ua)) return "PC Windows";
  if (/Macintosh/.test(ua)) return "Mac";
  if (/Linux/.test(ua)) return "Linux";
  return "Lainnya";
}
