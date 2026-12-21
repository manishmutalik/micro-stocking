/**
 * The exceptions inbox (design O1): every problem that needs a person, grouped by urgency (overdue,
 * due within the hour, later), most urgent first (OPS-03), each with its suggested fix. Recently
 * resolved entries are listed below with who closed them and why.
 *
 * Feature: exceptions. App: Ops console. Rules: OPS-01, OPS-03.
 */
import type { components } from "@microstock/api-client";
import { ExceptionCard, type StockistOption } from "./ExceptionCard";

type Entry = components["schemas"]["OpsExceptionView"];

/** Props for {@link ExceptionsScreen}. */
export interface ExceptionsScreenProps {
  readonly open: readonly Entry[];
  readonly resolved: readonly Entry[];
  readonly stockists: readonly StockistOption[];
  readonly timezone: string;
  readonly now: number;
  readonly loadError?: string;
}

const HOUR_MS = 60 * 60 * 1000;

/** Splits entries into urgency groups; the backend already sorts them by due time. */
export function urgencyGroups(open: readonly Entry[], now: number) {
  const overdue = open.filter((e) => e.dueAt && Date.parse(e.dueAt) < now);
  const soon = open.filter(
    (e) => e.dueAt && Date.parse(e.dueAt) >= now && Date.parse(e.dueAt) < now + HOUR_MS,
  );
  const later = open.filter((e) => !e.dueAt || Date.parse(e.dueAt) >= now + HOUR_MS);
  return [
    { title: "Overdue", entries: overdue },
    { title: "Due within the hour", entries: soon },
    { title: "Later", entries: later },
  ];
}

/** The inbox. */
export function ExceptionsScreen({
  open,
  resolved,
  stockists,
  timezone,
  now,
  loadError,
}: ExceptionsScreenProps) {
  const time = (iso: string) =>
    new Date(iso).toLocaleString("en-IN", {
      timeZone: timezone,
      hour: "numeric",
      minute: "2-digit",
      day: "numeric",
      month: "short",
    });
  const dueLabel = (e: Entry) => (e.dueAt ? `Due ${time(e.dueAt)}` : `Raised ${time(e.createdAt)}`);
  return (
    <main className="flex flex-col gap-gutter-xl p-gutter-xl md:p-desktop-pad">
      <header className="flex flex-col gap-gutter-xs">
        <h1 className="text-title">Exceptions</h1>
        <p className="text-small text-on-surface-variant">
          {open.length === 0 ? "Nothing needs you right now." : `${open.length} open, most urgent first.`}
        </p>
      </header>
      {loadError ? (
        <p role="alert" className="text-small text-on-rose">
          {loadError}
        </p>
      ) : null}
      {urgencyGroups(open, now)
        .filter((g) => g.entries.length > 0)
        .map((group) => (
          <section key={group.title} aria-label={group.title} className="flex flex-col gap-gutter-md">
            <h2 className="text-heading">
              {group.title} ({group.entries.length})
            </h2>
            <div className="grid grid-cols-1 gap-gutter-lg lg:grid-cols-2">
              {group.entries.map((entry) => (
                <ExceptionCard key={entry.id} entry={entry} due={dueLabel(entry)} stockists={stockists} />
              ))}
            </div>
          </section>
        ))}
      {resolved.length > 0 ? (
        <section aria-label="Recently resolved" className="flex flex-col gap-gutter-sm">
          <h2 className="text-heading">Recently resolved</h2>
          <ul className="flex flex-col gap-gutter-xs text-small">
            {resolved.map((e) => (
              <li key={e.id} className="text-on-surface-variant">
                <span className="font-semibold text-on-surface">{e.title}</span> · {e.resolution} ·{" "}
                {e.resolvedBy}
                {e.resolvedAt ? ` · ${time(e.resolvedAt)}` : ""}
              </li>
            ))}
          </ul>
        </section>
      ) : null}
    </main>
  );
}
