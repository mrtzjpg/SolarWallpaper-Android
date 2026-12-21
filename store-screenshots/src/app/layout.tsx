import type { Metadata } from "next";
import { Geist_Mono, Inter, Inter_Tight } from "next/font/google";
import "./globals.css";

const display = Inter_Tight({
  subsets: ["latin"],
  weight: ["500", "600", "700"],
  display: "block",
  variable: "--font-display",
});
const body = Inter({
  subsets: ["latin"],
  weight: ["400", "500", "600"],
  display: "block",
  variable: "--font-body",
});
const mono = Geist_Mono({
  subsets: ["latin"],
  weight: ["400", "500"],
  display: "block",
  variable: "--font-mono",
});

export const metadata: Metadata = {
  title: "SolarWallpaper — Store Screenshots",
  description: "Design and export Google Play Pixel 10 Pro screenshots for SolarWallpaper.",
};

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="en">
      <body className={`${body.className} ${display.variable} ${body.variable} ${mono.variable}`}>
        {children}
      </body>
    </html>
  );
}
