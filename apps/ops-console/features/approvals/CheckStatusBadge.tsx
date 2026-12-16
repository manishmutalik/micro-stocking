/**
 * The status pill for a document check. Uses the fixed status colours with a word, never colour
 * alone.
 *
 * Feature: approvals. App: Ops console.
 */
import { StatusBadge } from "@microstock/ui";
import type { CheckStatus } from "./model";

const look = {
  MISSING: { status: "low_stock", label: "Missing" },
  PENDING: { status: "packing", label: "In review" },
  APPROVED: { status: "delivered", label: "Approved" },
  REJECTED: { status: "failed", label: "Rejected" },
} as const;

/** A pill for one check's status. */
export function CheckStatusBadge({ status }: { readonly status: CheckStatus }) {
  return <StatusBadge status={look[status].status} label={look[status].label} />;
}
