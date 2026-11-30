"use server";

import { revalidatePath } from "next/cache";
import { redirect } from "next/navigation";
import { checkPassword, createSession, destroySession, requireAdmin } from "./auth";
import { sql } from "./db";
import { durationLabel, generateKey, normalizeKey } from "./license";

export async function loginAction(_prev: { error?: string } | undefined, form: FormData) {
  // Jeda kecil untuk memperlambat tebak-tebakan password
  await new Promise((r) => setTimeout(r, 400));
  if (!checkPassword(String(form.get("password") ?? ""))) return { error: "Password salah" };
  await createSession();
  redirect("/admin");
}

export async function logoutAction() {
  await destroySession();
  redirect("/admin/login");
}

export type CreateKeysState = { keys?: string[]; error?: string; summary?: string };

export async function createKeysAction(_prev: CreateKeysState | undefined, form: FormData): Promise<CreateKeysState> {
  await requireAdmin();
  const durationRaw = String(form.get("duration") ?? "");
  const customDays = Number(form.get("customDays") ?? 0);
  const qty = Math.min(Math.max(Number(form.get("qty") ?? 1), 1), 200);
  const maxDevices = Math.min(Math.max(Number(form.get("maxDevices") ?? 1), 1), 20);
  const note = String(form.get("note") ?? "").slice(0, 200) || null;
  const features = {
    push: form.get("f_push") === "on",
    auto_reply: form.get("f_auto_reply") === "on",
  };
  if (!features.push && !features.auto_reply) return { error: "Pilih minimal 1 fitur" };

  let days: number | null;
  if (durationRaw === "lifetime") days = null;
  else if (durationRaw === "custom") days = Math.round(customDays);
  else days = Number(durationRaw);
  if (days !== null && (!Number.isFinite(days) || days < 1 || days > 3650)) return { error: "Durasi tidak valid" };

  // Semua key = akses penuh; paket "full" dipakai hanya untuk relasi tabel
  await sql`INSERT INTO plans (id, name, features) VALUES ('full', 'Full Akses', '{}'::jsonb) ON CONFLICT (id) DO NOTHING`;

  const keys: string[] = [];
  while (keys.length < qty) {
    const k = generateKey();
    const inserted = (await sql`
      INSERT INTO license_keys (key, plan_id, duration_days, max_devices, note, features)
      VALUES (${k}, 'full', ${days}, ${maxDevices}, ${note}, ${JSON.stringify(features)}::jsonb)
      ON CONFLICT (key) DO NOTHING RETURNING key`) as any[];
    if (inserted.length) keys.push(k);
  }
  revalidatePath("/admin");
  return {
    keys,
    summary: `${keys.length} key · ${durationLabel(days)} · ${maxDevices} HP · ${[features.push && "Push", features.auto_reply && "Auto Reply"].filter(Boolean).join(" + ")}`,
  };
}
export async function keyAction(form: FormData) {
  await requireAdmin();
  const key = normalizeKey(form.get("key"));
  const op = String(form.get("op") ?? "");
  switch (op) {
    case "revoke":
      await sql`UPDATE license_keys SET status = 'revoked' WHERE key = ${key}`;
      break;
    case "restore":
      await sql`UPDATE license_keys SET status = 'active' WHERE key = ${key}`;
      break;
    case "lock":
      await sql`UPDATE license_keys SET status = 'locked' WHERE key = ${key}`;
      break;
    case "unlock":
      await sql`UPDATE license_keys SET status = 'active' WHERE key = ${key}`;
      break;
    case "feature": {
      // Nyalakan/matikan satu fitur untuk key ini
      const name = String(form.get("feature") ?? "");
      if (!["push", "auto_reply"].includes(name)) break;
      const rows = (await sql`SELECT features FROM license_keys WHERE key = ${key}`) as any[];
      const cur = { push: true, auto_reply: true, ...(rows[0]?.features ?? {}) } as Record<string, boolean>;
      cur[name] = !cur[name];
      await sql`UPDATE license_keys SET features = ${JSON.stringify(cur)}::jsonb WHERE key = ${key}`;
      break;
    }
    case "reset":
      await sql`DELETE FROM activations WHERE key = ${key}`;
      break;
    case "extend": {
      const days = Math.min(Math.max(Number(form.get("days") ?? 0), 1), 3650);
      // Belum aktif → tambah durasi. Sudah aktif → mundurkan tanggal kadaluarsa (dari sekarang jika sudah lewat).
      await sql`
        UPDATE license_keys SET
          duration_days = CASE WHEN activated_at IS NULL AND duration_days IS NOT NULL THEN duration_days + ${days} ELSE duration_days END,
          expires_at = CASE WHEN activated_at IS NOT NULL AND expires_at IS NOT NULL
                            THEN GREATEST(expires_at, now()) + make_interval(days => ${days}) ELSE expires_at END
        WHERE key = ${key}`;
      break;
    }
    case "delete":
      await sql`DELETE FROM license_keys WHERE key = ${key}`;
      break;
  }
  revalidatePath("/admin");
}
