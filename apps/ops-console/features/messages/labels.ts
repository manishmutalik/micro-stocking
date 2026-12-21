/**
 * Plain-English labels for the message log: who a message is for, which channel, and its outcome.
 *
 * Feature: messages. App: Ops console. Rules: NTF-02.
 */
import type { Status } from "@microstock/ui";

/** Audience codes as people say them. */
export const audienceLabel: Record<string, string> = {
  CUSTOMER: "Customer",
  BRAND: "Brand",
  STOCKIST: "Stockist",
  OPS: "Ops",
  USER: "Sign-in",
};

/** Channel codes as people say them. */
export const channelLabel: Record<string, string> = {
  WHATSAPP: "WhatsApp",
  SMS: "SMS",
  PUSH: "Push",
  EMAIL: "Email",
};

/** Message status → badge colour and word (meaning never relies on colour alone). */
export const outcome: Record<string, { status: Status; label: string }> = {
  SENT: { status: "delivered", label: "Sent" },
  QUEUED: { status: "assigned", label: "Waiting to retry" },
  FAILED: { status: "failed", label: "Failed" },
  SKIPPED: { status: "placed", label: "Skipped" },
};

/** `order_paid.customer` → "Order paid". */
export function messageName(key: string): string {
  const event = key.split(".")[0] ?? key;
  const words = event.replaceAll("_", " ");
  return words.charAt(0).toUpperCase() + words.slice(1);
}

/** Language codes as people say them (NTF-03). */
export const languageLabel: Record<string, string> = { en: "English", hi: "Hindi", mr: "Marathi" };
