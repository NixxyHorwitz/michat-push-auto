import { sql } from "./db";

/**
 * Terjemahkan kode model HP (mis. "23108RN04Y") jadi nama pasaran ("Redmi 13C").
 *
 * Sumber: daftar perangkat resmi Google Play (CSV publik ±4,8 MB, ±55 ribu baris):
 * kolom "Retail Branding","Marketing Name","Device","Model".
 * Hasil disimpan di tabel device_names supaya CSV tidak diunduh ulang untuk model yang sudah dikenal.
 */
const CATALOG_URL = "https://storage.googleapis.com/play_public/supported_devices.csv";

type Entry = { brand: string; name: string };
let catalogPromise: Promise<Map<string, Entry>> | null = null;
let tableReady = false;

/** Parse satu baris CSV sederhana (mendukung tanda kutip & koma di dalam kutip) */
function parseCsvLine(line: string): string[] {
  const out: string[] = [];
  let cur = "";
  let quoted = false;
  for (let i = 0; i < line.length; i++) {
    const c = line[i];
    if (quoted) {
      if (c === '"' && line[i + 1] === '"') { cur += '"'; i++; }
      else if (c === '"') quoted = false;
      else cur += c;
    } else if (c === '"') quoted = true;
    else if (c === ",") { out.push(cur); cur = ""; }
    else cur += c;
  }
  out.push(cur);
  return out;
}

async function loadCatalog(): Promise<Map<string, Entry>> {
  const res = await fetch(CATALOG_URL, { cache: "no-store" });
  if (!res.ok) throw new Error(`Katalog HP gagal diunduh (${res.status})`);
  const buf = Buffer.from(await res.arrayBuffer());
  // File resminya UTF-16LE (ada BOM FF FE)
  const text = buf[0] === 0xff && buf[1] === 0xfe ? buf.toString("utf16le") : buf.toString("utf8");
  const map = new Map<string, Entry>();
  for (const line of text.replace(/^﻿/, "").split(/\r?\n/).slice(1)) {
    if (!line) continue;
    const [brand, name, , model] = parseCsvLine(line);
    if (!model || !name) continue;
    const key = model.trim().toUpperCase();
    if (!map.has(key)) map.set(key, { brand: brand.trim(), name: name.trim() });
  }
  return map;
}

function catalog(): Promise<Map<string, Entry>> {
  if (!catalogPromise) {
    catalogPromise = loadCatalog().catch((e) => {
      catalogPromise = null; // biar bisa dicoba lagi lain kali
      throw e;
    });
  }
  return catalogPromise;
}

async function ensureTable() {
  if (tableReady) return;
  await sql`CREATE TABLE IF NOT EXISTS device_names (
    model TEXT PRIMARY KEY,
    pretty TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
  )`;
  tableReady = true;
}

/** "Xiaomi 23108RN04Y" → { maker: "Xiaomi", model: "23108RN04Y" } */
export function splitDeviceName(raw: string): { maker: string; model: string } {
  const t = raw.trim();
  const i = t.indexOf(" ");
  return i < 0 ? { maker: "", model: t } : { maker: t.slice(0, i), model: t.slice(i + 1).trim() };
}

function pretty(entry: Entry): string {
  const { brand, name } = entry;
  // "Redmi" + "Redmi 13C" → "Redmi 13C";  "Samsung" + "Galaxy A51" → "Samsung Galaxy A51"
  return name.toLowerCase().startsWith(brand.toLowerCase()) ? name : `${brand} ${name}`;
}

/**
 * Terjemahkan banyak nama perangkat mentah sekaligus.
 * Return map: nama mentah → nama pasaran (atau null kalau tidak ketemu di katalog).
 */
export async function resolveDeviceNames(raws: string[]): Promise<Record<string, string | null>> {
  const result: Record<string, string | null> = {};
  const unique = [...new Set(raws.map((r) => r.trim()).filter(Boolean))];
  if (!unique.length) return result;
  await ensureTable();

  const models = unique.map((r) => splitDeviceName(r).model.toUpperCase());
  const cached = (await sql`SELECT model, pretty FROM device_names WHERE model = ANY(${models})`) as {
    model: string;
    pretty: string | null;
  }[];
  const cache = new Map(cached.map((r) => [r.model, r.pretty]));

  const missing = models.filter((m) => !cache.has(m));
  if (missing.length) {
    try {
      const cat = await catalog();
      for (const m of new Set(missing)) {
        const entry = cat.get(m);
        const name = entry ? pretty(entry) : null;
        cache.set(m, name);
        // Simpan juga yang tidak ketemu (null) supaya tidak dicari ulang terus
        await sql`INSERT INTO device_names (model, pretty) VALUES (${m}, ${name}) ON CONFLICT (model) DO NOTHING`;
      }
    } catch (e) {
      console.error("device catalog error", e);
    }
  }

  for (const raw of unique) result[raw] = cache.get(splitDeviceName(raw).model.toUpperCase()) ?? null;
  return result;
}
