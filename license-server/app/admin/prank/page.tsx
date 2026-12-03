import Link from "next/link";
import { revalidatePath } from "next/cache";
import { requireAdmin } from "@/lib/auth";
import { logoutAction } from "@/lib/actions";
import { sql } from "@/lib/db";
import { deviceFromUA, ensurePrankTable, type PrankHit } from "@/lib/prank";
import ConfirmButton from "../ConfirmButton";

export const dynamic = "force-dynamic";

const fmt = (iso: string) =>
  new Date(iso).toLocaleString("id-ID", {
    timeZone: "Asia/Jakarta",
    day: "2-digit",
    month: "short",
    hour: "2-digit",
    minute: "2-digit",
  });

async function deleteHit(formData: FormData) {
  "use server";
  await requireAdmin();
  const id = Number(formData.get("id"));
  if (id) await sql`DELETE FROM prank_hits WHERE id = ${id}`;
  revalidatePath("/admin/prank");
}

async function clearHits() {
  "use server";
  await requireAdmin();
  await sql`DELETE FROM prank_hits`;
  revalidatePath("/admin/prank");
}

export default async function PrankAdminPage() {
  await requireAdmin();
  await ensurePrankTable();
  const rows = (await sql`SELECT * FROM prank_hits ORDER BY created_at DESC LIMIT 1000`) as PrankHit[];
  const today = rows.filter((r) => Date.now() - new Date(r.created_at).getTime() < 86_400_000).length;

  return (
    <>
      <header className="appbar">
        <div className="appbar-inner">
          <div className="logo" aria-hidden>🤣</div>
          <div className="appbar-title">
            <strong>Korban Prank</strong>
            <span>Yang ngisi form /prank</span>
          </div>
          <Link href="/admin" className="btn-link">🔑 Key</Link>
          <form action={logoutAction}>
            <button className="btn-ghost" aria-label="Keluar">Keluar</button>
          </form>
        </div>
      </header>

      <main className="wrap">
        <nav className="chips" aria-label="Ringkasan">
          <span className="chip on"><b>{rows.length}</b><span>Total</span></span>
          <span className="chip"><b>{today}</b><span>24 jam</span></span>
        </nav>

        <p className="muted versions">
          Link prank: <a href="/prank" target="_blank">/prank</a>
        </p>

        {rows.length === 0 ? (
          <p className="empty">Belum ada yang kena.</p>
        ) : (
          <>
            <ul className="key-list">
              {rows.map((r) => (
                <li key={r.id} className="key-card active">
                  <div className="key-top">
                    <span className="key-code">🙋 {r.name}</span>
                    <form action={deleteHit}>
                      <input type="hidden" name="id" value={r.id} />
                      <button className="btn-ghost" aria-label={`Hapus ${r.name}`}>Hapus</button>
                    </form>
                  </div>
                  <p className="key-dates">
                    {deviceFromUA(r.user_agent)} · {fmt(r.created_at)}
                  </p>
                </li>
              ))}
            </ul>
            <form action={clearHits} style={{ marginTop: 16 }}>
              <ConfirmButton className="btn-ghost" message="Hapus semua daftar korban prank?">
                🗑 Hapus semua
              </ConfirmButton>
            </form>
          </>
        )}

        <p className="credit">Made by Nixxy</p>
      </main>
    </>
  );
}
