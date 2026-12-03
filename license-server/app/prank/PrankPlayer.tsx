"use client";

import { useRef, useState } from "react";

/** Penguat suara di atas volume 100% (Web Audio). 3 = ~3x lebih keras, agak pecah. */
const BOOST = 3;

const C = {
  bg: "#F0EBF8",
  accent: "#673AB7",
  text: "#202124",
  sub: "#5F6368",
  line: "#DADCE0",
  error: "#D93025",
};

export default function PrankPlayer() {
  const audioRef = useRef<HTMLAudioElement | null>(null);
  const [name, setName] = useState("");
  const [error, setError] = useState("");
  const [sending, setSending] = useState(false);
  const [pranked, setPranked] = useState(false);

  const play = () => {
    // Dipanggil langsung dari klik Kirim → browser pasti izinin suara
    const audio = audioRef.current ?? new Audio("/prank.mp3");
    audioRef.current = audio;
    audio.loop = true;
    audio.volume = 1;
    try {
      const Ctx = window.AudioContext || (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
      const ctx = new Ctx();
      const gain = ctx.createGain();
      gain.gain.value = BOOST;
      ctx.createMediaElementSource(audio).connect(gain).connect(ctx.destination);
      ctx.resume().catch(() => {});
    } catch {
      /* tanpa boost tetap bunyi di volume penuh */
    }
    audio.play().catch(() => {});
  };

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    const n = name.trim();
    if (!n) {
      setError("Ini adalah pertanyaan wajib");
      return;
    }
    setError("");
    setSending(true);
    play();
    setPranked(true);
    fetch("/api/prank", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ name: n }),
      keepalive: true,
    }).catch(() => {});
  };

  if (pranked) {
    return (
      <main style={{ minHeight: "100dvh", display: "grid", placeItems: "center", padding: 16, textAlign: "center" }}>
        <div>
          <div style={{ fontSize: 96, animation: "prank-shake .15s infinite" }}>🤣</div>
          <h1 style={{ fontSize: 32, margin: "12px 0 4px" }}>KENA PRANK, {name.trim().toUpperCase()}!</h1>
          <p style={{ opacity: 0.7 }}>Made by Nixxy</p>
        </div>
        <style>{shake}</style>
      </main>
    );
  }

  return (
    <main style={{ minHeight: "100dvh", background: C.bg, color: C.text, padding: "12px 16px 40px", fontFamily: "Roboto, Arial, sans-serif" }}>
      <form onSubmit={submit} style={{ maxWidth: 640, margin: "0 auto", display: "grid", gap: 12 }} noValidate>
        <section style={{ ...card, borderTop: `10px solid ${C.accent}`, padding: 0 }}>
          <div style={{ padding: "22px 24px 18px" }}>
            <h1 style={{ fontSize: 30, fontWeight: 400, margin: 0 }}>Survei Singkat</h1>
            <p style={{ margin: "10px 0 0", fontSize: 14, color: C.sub }}>
              Isi nama kamu dulu ya, cuma butuh 5 detik 🙏
            </p>
          </div>
          <div style={{ borderTop: `1px solid ${C.line}`, padding: "12px 24px", fontSize: 14, color: C.error }}>
            * Menunjukkan pertanyaan yang wajib diisi
          </div>
        </section>

        <section style={{ ...card, border: `1px solid ${error ? C.error : C.line}` }}>
          <label htmlFor="nama" style={{ fontSize: 16, display: "block", marginBottom: 16, color: C.text, fontWeight: 400, textTransform: "none", letterSpacing: 0 }}>
            Siapa nama kamu? <span style={{ color: C.error }}>*</span>
          </label>
          <input
            id="nama"
            value={name}
            onChange={(e) => setName(e.target.value)}
            maxLength={60}
            autoComplete="name"
            placeholder="Jawaban Anda"
            style={{
              width: "100%",
              maxWidth: 360,
              border: "none",
              borderBottom: `1px solid ${error ? C.error : C.line}`,
              padding: "6px 0",
              fontSize: 14,
              outline: "none",
              background: "transparent",
              color: C.text,
            }}
            onFocus={(e) => (e.currentTarget.style.borderBottom = `2px solid ${C.accent}`)}
            onBlur={(e) => (e.currentTarget.style.borderBottom = `1px solid ${error ? C.error : C.line}`)}
          />
          {error && <p style={{ color: C.error, fontSize: 12, margin: "10px 0 0" }}>⚠ {error}</p>}
        </section>

        <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center" }}>
          <button
            type="submit"
            disabled={sending}
            style={{ background: C.accent, color: "#fff", border: "none", borderRadius: 4, padding: "9px 24px", fontSize: 14, fontWeight: 500, cursor: "pointer" }}
          >
            Kirim
          </button>
          <button
            type="button"
            onClick={() => { setName(""); setError(""); }}
            style={{ background: "none", border: "none", color: C.accent, fontSize: 14, cursor: "pointer" }}
          >
            Kosongkan formulir
          </button>
        </div>
      </form>
    </main>
  );
}

const card: React.CSSProperties = {
  background: "#fff",
  borderRadius: 8,
  padding: 24,
  border: "1px solid #DADCE0",
  overflow: "hidden",
};

const shake = `@keyframes prank-shake{0%{transform:translate(0,0) rotate(0)}25%{transform:translate(-6px,3px) rotate(-6deg)}50%{transform:translate(5px,-4px) rotate(5deg)}75%{transform:translate(-3px,5px) rotate(-3deg)}100%{transform:translate(0,0) rotate(0)}}`;
