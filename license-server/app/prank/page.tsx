import type { Metadata } from "next";
import PrankPlayer from "./PrankPlayer";

export const metadata: Metadata = {
  title: "Lihat ini deh 👀",
  robots: { index: false, follow: false },
};

export default function PrankPage() {
  return <PrankPlayer />;
}
