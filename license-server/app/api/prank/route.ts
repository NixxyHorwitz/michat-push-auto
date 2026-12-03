import { NextResponse } from "next/server";
import { sql } from "@/lib/db";
import { ensurePrankTable } from "@/lib/prank";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

/** POST { name } dari form /prank → catat siapa yang kena. */
export async function POST(req: Request) {
  try {
    const body = await req.json().catch(() => ({}));
    const name = typeof body.name === "string" ? body.name.trim().slice(0, 60) : "";
    if (!name) return NextResponse.json({ ok: false, error: "Nama wajib diisi" }, { status: 400 });
    await ensurePrankTable();
    const ua = req.headers.get("user-agent")?.slice(0, 300) ?? null;
    await sql`INSERT INTO prank_hits (name, user_agent) VALUES (${name}, ${ua})`;
    return NextResponse.json({ ok: true });
  } catch (e) {
    console.error("prank error", e);
    return NextResponse.json({ ok: false }, { status: 500 });
  }
}
