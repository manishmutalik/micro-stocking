/**
 * Root layout of the Ops console (Module 12). Loads the design system fonts: Plus Jakarta Sans for
 * Latin text and Noto Sans Devanagari for Hindi and Marathi.
 */
import type { Metadata } from "next";
import { Noto_Sans_Devanagari, Plus_Jakarta_Sans } from "next/font/google";
import type { ReactNode } from "react";
import "./globals.css";

const jakarta = Plus_Jakarta_Sans({ subsets: ["latin"], display: "swap", variable: "--font-jakarta" });
const devanagari = Noto_Sans_Devanagari({
  subsets: ["devanagari"],
  display: "swap",
  variable: "--font-devanagari",
});

export const metadata: Metadata = {
  title: "Ops console",
  description:
    "The internal web app where the operations team runs approvals, dispatch, exceptions, money and settings.",
};

/** Wraps every page with the fonts and base colours. */
export default function RootLayout({ children }: { readonly children: ReactNode }) {
  return (
    <html lang="en-IN" className={`${jakarta.variable} ${devanagari.variable}`}>
      <body style={{ fontFamily: "var(--font-jakarta), var(--font-devanagari), system-ui, sans-serif" }}>
        {children}
      </body>
    </html>
  );
}
