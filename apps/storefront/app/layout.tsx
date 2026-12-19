/**
 * Root layout of the Storefront (Module 10). Loads the design system fonts (Plus Jakarta Sans for
 * Latin text, Noto Sans Devanagari for Hindi and Marathi) and the approved brand fonts (CAT-06),
 * each as a CSS variable a brand theme can pick.
 */
import type { Metadata, Viewport } from "next";
import { DM_Sans, Fraunces, Lora, Noto_Sans_Devanagari, Plus_Jakarta_Sans } from "next/font/google";
import type { ReactNode } from "react";
import "./globals.css";

const jakarta = Plus_Jakarta_Sans({ subsets: ["latin"], display: "swap", variable: "--font-jakarta" });
const devanagari = Noto_Sans_Devanagari({
  subsets: ["devanagari"],
  display: "swap",
  variable: "--font-devanagari",
});
const fraunces = Fraunces({ subsets: ["latin"], display: "swap", variable: "--font-fraunces" });
const lora = Lora({ subsets: ["latin"], display: "swap", variable: "--font-lora" });
const dmSans = DM_Sans({ subsets: ["latin"], display: "swap", variable: "--font-dm-sans" });

export const metadata: Metadata = {
  title: "Storefront",
  description: "Same-day delivery in Pune from independent food brands.",
};

export const viewport: Viewport = {
  width: "device-width",
  initialScale: 1,
  themeColor: "#FAF7F2",
};

/** Wraps every page with the fonts and base colours. */
export default function RootLayout({ children }: { readonly children: ReactNode }) {
  const fonts = [jakarta, devanagari, fraunces, lora, dmSans].map((font) => font.variable).join(" ");
  return (
    <html lang="en-IN" className={fonts}>
      <body
        className="antialiased"
        style={{ fontFamily: "var(--font-jakarta), var(--font-devanagari), system-ui, sans-serif" }}
      >
        {children}
      </body>
    </html>
  );
}
