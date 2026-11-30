import { neon, type NeonQueryFunction } from "@neondatabase/serverless";

// Koneksi dibuat saat query pertama (bukan saat file dimuat), supaya `next build`
// tetap berhasil walaupun DATABASE_URL belum diset di lingkungan build.
let client: NeonQueryFunction<false, false> | null = null;

function db(): NeonQueryFunction<false, false> {
  if (!client) {
    const url = process.env.DATABASE_URL;
    if (!url) throw new Error("DATABASE_URL belum diset (Vercel → Settings → Environment Variables)");
    client = neon(url);
  }
  return client;
}

export const sql = ((strings: TemplateStringsArray, ...values: unknown[]) =>
  db()(strings, ...values)) as unknown as NeonQueryFunction<false, false>;

export type Features = {
  push?: boolean;
  auto_reply?: boolean;
  custom_message?: boolean;
  gender_icon?: boolean;
};

export type Plan = { id: string; name: string; features: Features };

export type LicenseRow = {
  key: string;
  plan_id: string;
  plan_name: string;
  features: Features;
  duration_days: number | null;
  max_devices: number;
  status: "active" | "revoked" | "locked";
  key_features: Features | null;
  devices: string | null;
  note: string | null;
  created_at: string;
  activated_at: string | null;
  expires_at: string | null;
  device_count: number;
  last_seen: string | null;
};
