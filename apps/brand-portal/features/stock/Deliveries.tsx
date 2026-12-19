/**
 * Recent deliveries (inbound notes): where each went, how many units, and what the stockist found.
 * Notes still on the way can be reprinted or cancelled.
 *
 * Feature: stock. App: Brand portal. Rules: INV-02 (refused cartons are shown with the reason).
 */
import type { components } from "@microstock/api-client";
import { StatusBadge, type Status } from "@microstock/ui";
import Link from "next/link";
import { cancelDelivery } from "./actions";
import { formatDate } from "./format";

type Note = components["schemas"]["InboundNoteView"];

const look: Record<Note["status"], { status: Status; label: string }> = {
  EXPECTED: { status: "assigned", label: "On the way" },
  RECEIVED: { status: "delivered", label: "Received" },
  RECEIVED_WITH_ISSUES: { status: "issue", label: "Received with issues" },
  CANCELLED: { status: "failed", label: "Cancelled" },
};

/** The deliveries list. */
export function Deliveries({ notes }: { readonly notes: readonly Note[] }) {
  if (notes.length === 0) return <p className="text-small text-on-surface-variant">No deliveries yet.</p>;
  return (
    <ul className="flex flex-col gap-gutter-sm">
      {notes.map((note) => (
        <li
          key={note.id}
          className="flex flex-col gap-gutter-xs rounded-card border border-outline bg-surface-container-lowest p-gutter-md"
        >
          <div className="flex flex-wrap items-center justify-between gap-gutter-sm">
            <span className="text-small font-semibold">
              {note.stockistName} · {note.areaName ?? ""} · {note.totalUnits} units in {note.cartons.length}{" "}
              cartons
            </span>
            <StatusBadge {...look[note.status]} />
          </div>
          <span className="text-caption text-on-surface-variant">
            Planned {formatDate(note.createdAt)}
            {note.receivedAt ? ` · received ${formatDate(note.receivedAt)}` : ""}
          </span>
          {note.cartons
            .filter((c) => c.issue)
            .map((c) => (
              <span key={c.id} className="text-caption text-on-rose">
                {c.labelCode} ({c.skuName}): {c.issue}
              </span>
            ))}
          {note.status === "EXPECTED" ? (
            <div className="flex gap-gutter-md">
              <Link href={`/stock/labels?notes=${note.id}`} className="text-small underline">
                Print labels
              </Link>
              <form action={cancelDelivery}>
                <input type="hidden" name="noteId" value={note.id} />
                <button type="submit" className="text-small text-on-surface-variant underline">
                  Cancel
                </button>
              </form>
            </div>
          ) : null}
        </li>
      ))}
    </ul>
  );
}
