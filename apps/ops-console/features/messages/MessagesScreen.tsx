/**
 * The message log: every WhatsApp, SMS and email the network sent, newest first, with its outcome
 * (NTF-02), filtered by outcome or audience. Counts for the last 24 hours sit on top.
 *
 * Feature: messages. App: Ops console. Rules: NTF-01, NTF-02, NTF-04.
 */
import type { components } from "@microstock/api-client";
import { Card } from "@microstock/ui";
import Link from "next/link";
import { audienceLabel, outcome } from "./labels";
import { MessageRow } from "./MessageRow";

type Log = components["schemas"]["NotificationLogView"];

/** Props for {@link MessagesScreen}. */
export interface MessagesScreenProps {
  readonly log: Log;
  readonly status?: string;
  readonly audience?: string;
  readonly timezone: string;
  readonly loadError?: string;
}

const statusFilters = ["SENT", "QUEUED", "FAILED"] as const;
const audienceFilters = ["CUSTOMER", "BRAND", "STOCKIST", "OPS"] as const;

function href(status?: string, audience?: string): string {
  const query = new URLSearchParams();
  if (status) query.set("status", status);
  if (audience) query.set("audience", audience);
  const text = query.toString();
  return text ? `/messages?${text}` : "/messages";
}

function Filter({ label, to, current }: { label: string; to: string; current: boolean }) {
  return (
    <Link
      href={to}
      aria-current={current ? "page" : undefined}
      className="rounded-full border border-outline-variant px-gutter-md py-gutter-xs text-small aria-[current=page]:border-primary aria-[current=page]:bg-primary-tint aria-[current=page]:font-semibold"
    >
      {label}
    </Link>
  );
}

/** The log. */
export function MessagesScreen({ log, status, audience, timezone, loadError }: MessagesScreenProps) {
  const time = (iso?: string | null) =>
    iso
      ? new Date(iso).toLocaleString("en-IN", {
          timeZone: timezone,
          day: "numeric",
          month: "short",
          hour: "numeric",
          minute: "2-digit",
        })
      : "";
  const count = (s: string) => log.last24h[s] ?? 0;
  return (
    <main className="flex flex-col gap-gutter-xl p-gutter-xl md:p-desktop-pad">
      <header className="flex flex-wrap items-end justify-between gap-gutter-md">
        <div className="flex flex-col gap-gutter-xs">
          <h1 className="text-title">Messages</h1>
          <p className="text-small text-on-surface-variant">
            Every WhatsApp, SMS and email sent for orders, stock and payouts. Customer messages go out in the
            brand&apos;s name.
          </p>
        </div>
        <Link href="/messages/templates" className="text-small font-semibold text-primary underline">
          Message templates
        </Link>
      </header>
      {loadError ? (
        <p role="alert" className="text-small text-on-rose">
          {loadError}
        </p>
      ) : null}
      <section aria-label="Last 24 hours" className="grid grid-cols-2 gap-gutter-md md:grid-cols-4">
        {(["SENT", "QUEUED", "FAILED", "SKIPPED"] as const).map((s) => (
          <Card key={s}>
            <p className="text-caption text-on-surface-variant">{outcome[s]?.label} · last 24 h</p>
            <p className="text-title">{count(s)}</p>
          </Card>
        ))}
      </section>
      <nav aria-label="Filters" className="flex flex-wrap items-center gap-gutter-sm">
        <Filter label="All" to={href(undefined, audience)} current={!status} />
        {statusFilters.map((s) => (
          <Filter key={s} label={outcome[s]?.label ?? s} to={href(s, audience)} current={status === s} />
        ))}
        <span className="mx-gutter-sm h-6 w-px bg-outline-variant" aria-hidden />
        <Filter label="Everyone" to={href(status, undefined)} current={!audience} />
        {audienceFilters.map((a) => (
          <Filter key={a} label={audienceLabel[a] ?? a} to={href(status, a)} current={audience === a} />
        ))}
      </nav>
      <Card>
        {log.messages.length === 0 ? (
          <p className="text-small text-on-surface-variant">No messages match.</p>
        ) : (
          <ul className="flex flex-col">
            {log.messages.map((m) => (
              <MessageRow key={m.id} message={m} time={time(m.createdAt)} />
            ))}
          </ul>
        )}
      </Card>
    </main>
  );
}
