import type { Metadata } from "next";
import PrankPlayer from "./PrankPlayer";

export const metadata: Metadata = {
  title: "Survei Singkat",
  robots: { index: false, follow: false },
};

export default function PrankPage() {
  return <PrankPlayer />;
}
