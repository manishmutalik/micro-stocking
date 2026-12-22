/**
 * Words and colours for statements. Amounts come from the backend already added up (STF-03).
 *
 * Feature: billing. App: Brand portal. Rules: PAY-04.
 */
import type { components } from "@microstock/api-client";
import type { StatusBadgeProps } from "@microstock/ui";

/** A weekly statement as the backend sends it. */
export type Statement = components["schemas"]["StatementView"];

/** The badge of a statement's status. */
export function statementBadge(status: string): StatusBadgeProps {
  switch (status) {
    case "SCHEDULED":
      return { status: "assigned", label: "Scheduled" };
    case "PAID":
      return { status: "delivered", label: "Paid" };
    case "DUE":
      return { status: "low_stock", label: "To pay" };
    case "RECEIVED":
      return { status: "delivered", label: "Received" };
    case "CARRIED":
      return { status: "placed", label: "Carried over" };
    default:
      return { status: "placed", label: "Settled" };
  }
}

/** What happens with the money, in one line. */
export function outcomeLine(s: Statement): string {
  switch (s.status) {
    case "SCHEDULED":
      return `Payout on ${formatDay(s.dueOn)}`;
    case "PAID":
      return `Paid ${formatDay(s.settledAt)}`;
    case "DUE":
      return `Please pay by ${formatDay(s.dueOn)}`;
    case "RECEIVED":
      return `Received ${formatDay(s.settledAt)}`;
    case "CARRIED":
      return "Comes off your next payout";
    default:
      return "Nothing to pay";
  }
}

/** Formats an ISO date or time as "17 Dec 2026" (India time). */
export function formatDay(iso?: string | null): string {
  if (!iso) return "";
  return new Intl.DateTimeFormat("en-IN", {
    day: "numeric",
    month: "short",
    year: "numeric",
    timeZone: "Asia/Kolkata",
  }).format(new Date(iso));
}
