import Link from "next/link";
import { requireAdmin } from "@/lib/auth";
import { logoutAction } from "@/lib/actions";
import { sql } from "@/lib/db";
import { resolveDeviceNames } from "@/lib/devices";
import CopyButton from "../CopyButton";

export const dynamic = "force-dynamic";

type Install = {
  device_id: string;
  device_name: string | null;
  android_version: string | null;
  app_version: string | null;
  license_key: string | null;
  first_seen: string;
  last_seen: string;
  open_count: number;
  key_status: string | null;
};

const fmt = (iso: string) =>
  new Date(iso).toLocaleString("id-ID", {
    timeZone: "Asia/Jakarta",
    day: "2-digit",
    month: "short",
    hour: "2-digit",
    minute: "2-digit",
  });

function ago(iso: string) {
  const s = Math.max(0, (Date.now() - new Date(iso).getTime()) / 1000);
  if (s < 60) return "barusan";
  if (s < 3600) return `${Math.floor(s / 60)} mnt lalu`;
  if (s < 86400) return `${Math.floor(s / 3600)} jam lalu`;
  return `${Math.floor(s / 86400)} hari lalu`;
}

export default async function DevicesPage({ searchParams }: { searchParams: Promise<{ s?: string; q?: string }> }) {
  await requireAdmin();
  const { s = "all", q = "" } = await searchParams;

  await sql`CREATE TABLE IF NOT EXISTS installs (
    device_id TEXT PRIMARY KEY, device_name TEXT, android_version TEXT, app_version TEXT, license_key TEXT,
    first_seen TIMESTAMPTZ NOT NULL DEFAULT now(), last_seen TIMESTAMPTZ NOT NULL DEFAULT now(),
    open_count INTEGER NOT NULL DEFAULT 1)`;

  const rows = (await sql`
    SELECT i.*, k.status AS key_status
    FROM installs i LEFT JOIN license_keys k ON k.key = i.license_key
    ORDER BY i.last_seen DESC
    LIMIT 1000`) as Install[];

  const names = await resolveDeviceNames(rows.map((r) => r.device_name ?? "").filter(Boolean));
  const day = Date.now() - 86_400_000;
  const activeToday = rows.filter((r) => new Date(r.last_seen).getTime() > day);
  const withKey = rows.filter((r) => r.license_key);
  const noKey = rows.filter((r) => !r.license_key);

  const filters = [
    { id: "all", label: "Semua", n: rows.length },
    { id: "today", label: "Aktif 24j", n: activeToday.length },
    { id: "key", label: "Ada key", n: withKey.length },
    { id: "nokey", label: "Belum key", n: noKey.length },
  ];
  const term = q.trim().toLowerCase();
  const shown = (s === "today" ? activeToday : s === "key" ? withKey : s === "nokey" ? noKey : rows).filter((r) => {
    if (!term) return true;
    const pretty = r.device_name ? names[r.device_name] ?? "" : "";
    return [r.device_name, pretty, r.device_id, r.license_key].some((v) => (v ?? "").toLowerCase().includes(term));
  });
  const href = (id: string) => `/admin/devices${id === "all" ? "" : `?s=${id}`}`;

  // Versi app yang terpasang (buat tau berapa yang belum update)
  const versions = Object.entries(
    rows.reduce<Record<string, number>>((acc, r) => {
      const v = r.app_version ?? "?";
      acc[v] = (acc[v] ?? 0) + 1;
      return acc;
    }, {})
  ).sort((a, b) => b[1] - a[1]);

  return (
    <>
      <header className="appbar">
        <div className="appbar-inner">
          <div className="logo" aria-hidden>⚡</div>
          <div className="appbar-title">
            <strong>Perangkat</strong>
            <span>HP yang udah install app</span>
          </div>
          <Link href="/admin" className="btn-link">🔑 Key</Link>
          <form action={logoutAction}>
            <button className="btn-ghost" aria-label="Keluar">Keluar</button>
          </form>
        </div>
      </header>

      <main className="wrap">
        <nav className="chips" aria-label="Filter perangkat">
          {filters.map((f) => (
            <Link key={f.id} href={href(f.id)} className={`chip ${s === f.id ? "on" : ""}`}>
              <b>{f.n}</b>
              <span>{f.label}</span>
            </Link>
          ))}
        </nav>

        {versions.length > 0 && (
          <p className="muted versions">
            Versi app: {versions.map(([v, n]) => `v${v} (${n})`).join(" · ")}
          </p>
        )}

        <form className="search" role="search">
          {s !== "all" && <input type="hidden" name="s" value={s} />}
          <input name="q" defaultValue={q} placeholder="Cari HP, Device ID, atau key…" aria-label="Cari perangkat" />
          <button aria-label="Cari">🔍</button>
        </form>

        {shown.length === 0 ? (
          <p className="empty">Belum ada perangkat di sini.</p>
        ) : (
          <ul className="key-list">
            {shown.map((r) => {
              const pretty = r.device_name ? names[r.device_name] : null;
              const fresh = new Date(r.last_seen).getTime() > day;
              return (
                <li key={r.device_id} className={`key-card ${r.license_key ? "active" : "unused"}`}>
                  <div className="key-top">
                    <span className="key-code">📱 {pretty ?? r.device_name ?? "HP tidak dikenal"}</span>
                    <CopyButton text={r.device_id} label="Salin Device ID" />
                  </div>
                  {pretty && r.device_name && <p className="key-dates">{r.device_name}</p>}
                  <div className="key-meta">
                    <span className={`pill ${fresh ? "active" : "expired"}`}>{fresh ? "Aktif 24j" : "Jarang buka"}</span>
                    {r.license_key ? (
                      <span className="pill plan">🔑 {r.license_key}{r.key_status === "locked" ? " · 🔒" : ""}</span>
                    ) : (
                      <span className="pill unused">Belum masukin key</span>
                    )}
                  </div>
                  <p className="key-dates">
                    Android {r.android_version ?? "?"} · app v{r.app_version ?? "?"} · dibuka {r.open_count}×
                  </p>
                  <p className="key-dates">
                    Pertama {fmt(r.first_seen)} · terakhir {ago(r.last_seen)}
                  </p>
                  <p className="key-dates mono">ID {r.device_id}</p>
                </li>
              );
            })}
          </ul>
        )}

        <p className="credit">Made by Nixxy</p>
      </main>
    </>
  );
}
