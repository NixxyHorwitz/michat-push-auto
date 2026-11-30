import { NextResponse } from "next/server";
import { resolveDeviceNames, splitDeviceName } from "@/lib/devices";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

/**
 * GET /api/device-name?model=23108RN04Y          → { model, name: "Redmi 13C" }
 * GET /api/device-name?raw=Xiaomi%2023108RN04Y   → sama, dari "merk + model"
 */
export async function GET(req: Request) {
  const url = new URL(req.url);
  const raw = (url.searchParams.get("raw") ?? url.searchParams.get("model") ?? "").slice(0, 80).trim();
  if (!raw) return NextResponse.json({ error: "Isi parameter ?model= atau ?raw=" }, { status: 400 });
  const names = await resolveDeviceNames([raw]);
  const { maker, model } = splitDeviceName(raw);
  return NextResponse.json({ raw, maker: maker || null, model, name: names[raw] ?? null });
}
