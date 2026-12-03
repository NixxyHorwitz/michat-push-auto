"use client";

import { useEffect, useRef, useState } from "react";

/** Penguat suara di atas volume 100% (Web Audio). 3 = ~3x lebih keras, agak pecah. */
const BOOST = 3;

export default function PrankPlayer() {
  const audioRef = useRef<HTMLAudioElement | null>(null);
  const boosted = useRef(false);
  const [playing, setPlaying] = useState(false);

  useEffect(() => {
    const audio = new Audio("/prank.mp3");
    audio.loop = true;
    audio.volume = 1;
    audio.preload = "auto";
    audioRef.current = audio;

    const boost = () => {
      if (boosted.current) return;
      try {
        const Ctx = window.AudioContext || (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
        const ctx = new Ctx();
        const gain = ctx.createGain();
        gain.gain.value = BOOST;
        ctx.createMediaElementSource(audio).connect(gain).connect(ctx.destination);
        ctx.resume().catch(() => {});
        boosted.current = true;
      } catch {
        /* tanpa boost tetap bunyi di volume penuh */
      }
    };

    const tryPlay = () => {
      boost();
      audio.play().then(() => setPlaying(true)).catch(() => {});
    };

    // Coba langsung bunyi. Browser biasanya baru izinin suara setelah
    // pengunjung menyentuh layar, jadi interaksi pertama apa pun ikut memicu.
    audio.play().then(() => setPlaying(true)).catch(() => {});
    const events = ["pointerdown", "touchstart", "keydown", "click", "scroll", "wheel"];
    events.forEach((e) => window.addEventListener(e, tryPlay, { passive: true }));

    return () => {
      events.forEach((e) => window.removeEventListener(e, tryPlay));
      audio.pause();
    };
  }, []);

  return (
    <main
      onClick={() => audioRef.current?.play().then(() => setPlaying(true)).catch(() => {})}
      style={{
        minHeight: "100dvh",
        display: "grid",
        placeItems: "center",
        padding: 16,
        textAlign: "center",
        cursor: "pointer",
        userSelect: "none",
      }}
    >
      {playing ? (
        <div>
          <div style={{ fontSize: 96, animation: "prank-shake .15s infinite" }}>🤣</div>
          <h1 style={{ fontSize: 32, margin: "12px 0 4px" }}>KENA PRANK!</h1>
          <p style={{ opacity: 0.7 }}>Made by Nixxy</p>
        </div>
      ) : (
        <div>
          <div style={{ fontSize: 72 }}>🎁</div>
          <h1 style={{ fontSize: 26, margin: "12px 0 6px" }}>Ada kejutan buat lo</h1>
          <p style={{ opacity: 0.7, marginBottom: 20 }}>Ketuk di mana aja buat buka</p>
          <span
            style={{
              display: "inline-block",
              padding: "14px 28px",
              borderRadius: 16,
              background: "#FF3D71",
              color: "#fff",
              fontWeight: 700,
              fontSize: 18,
            }}
          >
            Buka 🎉
          </span>
        </div>
      )}
      <style>{`@keyframes prank-shake{0%{transform:translate(0,0) rotate(0)}25%{transform:translate(-6px,3px) rotate(-6deg)}50%{transform:translate(5px,-4px) rotate(5deg)}75%{transform:translate(-3px,5px) rotate(-3deg)}100%{transform:translate(0,0) rotate(0)}}`}</style>
    </main>
  );
}
