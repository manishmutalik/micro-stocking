"use client";
/**
 * The tracking page (design S5) and its three quiet actions, each a bottom sheet: reschedule,
 * add instructions and report an issue (design S6). While the payment is being confirmed the page
 * checks again every two seconds.
 *
 * Feature: tracking. App: Storefront. Rules: ORD-07, STF-05.
 */
import { formatInr } from "@microstock/ui";
import Link from "next/link";
import { useEffect, useState, type ReactNode } from "react";
import { imageSrc } from "@/lib/images";
import { loadTracking, reportIssue, reschedule, saveInstructions, type Tracking } from "./actions";

type Sheet = "reschedule" | "instructions" | "issue" | undefined;

// Status colours are the same for every brand (STF-06): paid sky, packing butter, on the way
// lavender, delivered sage, problems rose.
const STATUS_PILL: Record<string, string> = {
  PLACED: "bg-butter-tint text-on-butter",
  PAID: "bg-sky-tint text-on-sky",
  ASSIGNED: "bg-sky-tint text-on-sky",
  PACKED: "bg-butter-tint text-on-butter",
  PICKED_UP: "bg-[#EEEAFB] text-[#2E2466]",
  DELIVERED: "bg-sage-tint text-on-sage",
  RESCHEDULED: "bg-sky-tint text-on-sky",
  CANCELLED: "bg-rose-tint text-on-rose",
  FAILED_DELIVERY: "bg-rose-tint text-on-rose",
  REFUNDED: "bg-surface-container text-on-surface-variant",
};

const STEP_DOT: Record<string, string> = {
  PAID: "bg-sky text-on-sky",
  PACKED: "bg-butter text-on-butter",
  PICKED_UP: "bg-[#C9BEF2] text-[#2E2466]",
  DELIVERED: "bg-sage text-on-sage",
};

const timeFormat = new Intl.DateTimeFormat("en-IN", {
  hour: "numeric",
  minute: "2-digit",
  timeZone: "Asia/Kolkata",
});

/** The tracking screen. */
export function TrackingScreen({ token, initial }: { readonly token: string; readonly initial: Tracking }) {
  const [tracking, setTracking] = useState(initial);
  const [sheet, setSheet] = useState<Sheet>();
  const [toast, setToast] = useState<string | undefined>();

  // The payment is confirmed a moment after it is made; keep checking briefly.
  useEffect(() => {
    if (tracking.status !== "PLACED") return;
    let tries = 0;
    const timer = setInterval(() => {
      tries += 1;
      void loadTracking(token).then((next) => next && setTracking(next));
      if (tries >= 15) clearInterval(timer);
    }, 2000);
    return () => clearInterval(timer);
  }, [token, tracking.status]);

  const logo = imageSrc(tracking.logoUrl);
  const update = (next: Tracking, message: string) => {
    setTracking(next);
    setSheet(undefined);
    setToast(message);
    setTimeout(() => setToast(undefined), 5000);
  };

  return (
    <main className="mx-auto flex max-w-xl flex-col gap-gutter-lg px-card-pad py-gutter-xl">
      <header className="flex items-center gap-gutter-md">
        {logo && (
          // eslint-disable-next-line @next/next/no-img-element -- small logo
          <img src={logo} alt="" width={48} height={48} className="h-12 w-12 rounded-full" />
        )}
        <div className="flex flex-col">
          <span className="font-brand text-heading">{tracking.brandName}</span>
          <span className="text-caption text-on-surface-variant">Order #{tracking.orderNumber}</span>
        </div>
      </header>

      <section className="flex flex-col gap-gutter-md rounded-card border border-outline bg-surface-container-lowest p-card-pad">
        <span
          className={`self-start rounded-full px-gutter-md py-gutter-xs text-small ${STATUS_PILL[tracking.status] ?? ""}`}
        >
          {tracking.headline}
        </span>
        <h1 className="text-display text-pretty">{tracking.arrival}</h1>
        {tracking.status === "PLACED" && (
          <p className="text-small text-on-surface-variant">Confirming your payment…</p>
        )}
        <ol className="mt-gutter-sm flex flex-col">
          {tracking.timeline.map((step, index) => (
            <li key={step.key} className="flex gap-gutter-md">
              <div className="flex flex-col items-center">
                <span
                  className={`flex h-7 w-7 items-center justify-center rounded-full text-caption ${
                    step.state === "UPCOMING"
                      ? "border-2 border-outline-variant bg-surface-container-lowest"
                      : STEP_DOT[step.key]
                  } ${step.state === "CURRENT" ? "ring-4 ring-primary-tint" : ""}`}
                  aria-hidden="true"
                >
                  {step.state === "DONE" ? "✓" : ""}
                </span>
                {index < tracking.timeline.length - 1 && (
                  <span
                    className={`my-gutter-xs w-0.5 flex-1 ${step.state === "DONE" ? "bg-outline-variant" : "bg-outline"} min-h-6`}
                  />
                )}
              </div>
              <div className="flex flex-1 items-baseline justify-between pb-gutter-lg">
                <span
                  className={
                    step.state === "UPCOMING"
                      ? "text-body text-on-surface-variant"
                      : "text-body font-semibold"
                  }
                >
                  {step.label}
                  {step.state === "CURRENT" && (
                    <span className="ml-gutter-sm text-caption font-normal text-on-surface-variant">
                      in progress
                    </span>
                  )}
                </span>
                {step.at && (
                  <span className="text-caption text-on-surface-variant tabular-nums">
                    {timeFormat.format(new Date(step.at))}
                  </span>
                )}
              </div>
            </li>
          ))}
        </ol>
      </section>

      {(tracking.canChange || tracking.canReport) && (
        <div className="grid grid-cols-3 gap-gutter-sm">
          <ActionButton disabled={!tracking.canChange} onClick={() => setSheet("reschedule")}>
            Reschedule
          </ActionButton>
          <ActionButton disabled={!tracking.canChange} onClick={() => setSheet("instructions")}>
            Add instructions
          </ActionButton>
          <ActionButton disabled={!tracking.canReport} onClick={() => setSheet("issue")}>
            Report an issue
          </ActionButton>
        </div>
      )}

      {tracking.issues.length > 0 && (
        <section className="flex flex-col gap-gutter-sm">
          {tracking.issues.map((issue) => (
            <p
              key={issue.at}
              className="rounded-button bg-sage-tint px-gutter-lg py-gutter-md text-small text-on-sage"
            >
              {issue.message}
            </p>
          ))}
        </section>
      )}

      <section className="flex flex-col gap-gutter-sm rounded-card border border-outline bg-surface-container-lowest p-card-pad">
        <h2 className="text-heading">Your order</h2>
        <ul className="flex flex-col gap-gutter-xs">
          {tracking.lines.map((line) => (
            <li
              key={`${line.name}-${line.packSize}`}
              className="flex items-baseline justify-between text-body"
            >
              <span>
                {line.name}{" "}
                <span className="text-on-surface-variant">
                  · {line.packSize} × {line.quantity}
                </span>
              </span>
              <span className="tabular-nums">{formatInr(line.lineTotalPaise)}</span>
            </li>
          ))}
        </ul>
        <div className="my-gutter-xs border-t border-outline" />
        <Row
          label="Delivery"
          value={tracking.deliveryFeePaise === 0 ? "Free" : formatInr(tracking.deliveryFeePaise)}
        />
        {tracking.expressFeePaise > 0 && <Row label="Express" value={formatInr(tracking.expressFeePaise)} />}
        <Row
          label={`Paid${tracking.paymentMethod ? ` by ${tracking.paymentMethod === "CARD" ? "card" : "UPI"}` : ""}`}
          value={formatInr(tracking.totalPaise)}
          strong
        />
        {tracking.refundedPaise > 0 && <Row label="Refunded" value={formatInr(tracking.refundedPaise)} />}
      </section>

      <section className="flex flex-col gap-gutter-xs rounded-card border border-outline bg-surface-container-lowest p-card-pad">
        <h2 className="text-heading">Deliver to</h2>
        <p className="text-body">{tracking.address}</p>
        {tracking.instructions && (
          <p className="text-small text-on-surface-variant">Note for the rider: {tracking.instructions}</p>
        )}
      </section>

      <Link
        href={`/${tracking.brandSlug}`}
        className="self-center py-gutter-md text-body font-semibold text-link"
      >
        Order again
      </Link>

      {sheet === "reschedule" && (
        <BottomSheet title="Choose another day" onClose={() => setSheet(undefined)}>
          <RescheduleForm
            token={token}
            dates={tracking.rescheduleDates}
            onDone={(t) => update(t, "Delivery moved. We'll see you then.")}
          />
        </BottomSheet>
      )}
      {sheet === "instructions" && (
        <BottomSheet title="Instructions for the rider" onClose={() => setSheet(undefined)}>
          <InstructionsForm
            token={token}
            initial={tracking.instructions ?? ""}
            onDone={(t) => update(t, "Saved. The rider will see your note.")}
          />
        </BottomSheet>
      )}
      {sheet === "issue" && (
        <BottomSheet title="What went wrong?" onClose={() => setSheet(undefined)}>
          <IssueForm
            token={token}
            onDone={(t) =>
              update(t, t.issues.at(-1)?.message ?? "Thanks. We'll sort this out within 24 hours.")
            }
          />
        </BottomSheet>
      )}
      {toast && (
        <p
          role="status"
          className="animate-fade fixed inset-x-card-pad bottom-gutter-xl z-50 mx-auto max-w-md rounded-button bg-on-surface px-gutter-lg py-gutter-md text-center text-small text-surface"
        >
          {toast}
        </p>
      )}
    </main>
  );
}

function Row({
  label,
  value,
  strong = false,
}: {
  readonly label: string;
  readonly value: string;
  readonly strong?: boolean;
}) {
  return (
    <div className={`flex items-baseline justify-between ${strong ? "text-heading" : "text-body"}`}>
      <span className={strong ? "" : "text-on-surface-variant"}>{label}</span>
      <span className="tabular-nums">{value}</span>
    </div>
  );
}

function ActionButton({
  children,
  onClick,
  disabled,
}: {
  readonly children: ReactNode;
  readonly onClick: () => void;
  readonly disabled?: boolean;
}) {
  return (
    <button
      type="button"
      onClick={onClick}
      disabled={disabled}
      className="min-h-13 rounded-button border border-outline bg-surface-container-lowest px-gutter-sm text-small font-semibold disabled:opacity-40"
    >
      {children}
    </button>
  );
}

function BottomSheet({
  title,
  onClose,
  children,
}: {
  readonly title: string;
  readonly onClose: () => void;
  readonly children: ReactNode;
}) {
  useEffect(() => {
    const onKey = (event: KeyboardEvent) => event.key === "Escape" && onClose();
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onClose]);
  return (
    <div
      className="fixed inset-0 z-40 flex items-end justify-center md:items-center"
      role="dialog"
      aria-modal="true"
      aria-label={title}
    >
      <button
        type="button"
        aria-label="Close"
        onClick={onClose}
        className="animate-fade absolute inset-0 bg-on-surface/40"
      />
      <div className="animate-sheet relative flex w-full max-w-md flex-col gap-gutter-lg rounded-t-card bg-surface-container-lowest p-card-pad pb-[max(24px,env(safe-area-inset-bottom))] md:rounded-card">
        <div className="mx-auto h-1.5 w-12 rounded-full bg-outline-variant" />
        <h2 className="text-title">{title}</h2>
        {children}
      </div>
    </div>
  );
}

const dayFormat = new Intl.DateTimeFormat("en-IN", {
  weekday: "short",
  day: "numeric",
  month: "short",
  timeZone: "UTC",
});

function RescheduleForm({
  token,
  dates,
  onDone,
}: {
  readonly token: string;
  readonly dates: readonly string[];
  readonly onDone: (t: Tracking) => void;
}) {
  const [date, setDate] = useState(dates[0]);
  const [error, setError] = useState<string | undefined>();
  const [busy, setBusy] = useState(false);
  return (
    <>
      <div className="grid grid-cols-2 gap-gutter-md" role="radiogroup" aria-label="Day">
        {dates.map((d) => (
          <button
            key={d}
            type="button"
            role="radio"
            aria-checked={d === date}
            onClick={() => setDate(d)}
            className={`h-16 rounded-button border-2 text-body font-semibold ${d === date ? "border-primary bg-primary-tint" : "border-outline"}`}
          >
            {dayFormat.format(new Date(`${d}T00:00:00Z`))}
          </button>
        ))}
      </div>
      {error && <p className="text-small text-on-rose">{error}</p>}
      <SheetButton
        busy={busy}
        disabled={!date}
        onClick={async () => {
          if (!date) return;
          setBusy(true);
          const result = await reschedule(token, date);
          setBusy(false);
          if ("ok" in result) onDone(result.ok);
          else setError(result.error);
        }}
      >
        Move delivery
      </SheetButton>
    </>
  );
}

function InstructionsForm({
  token,
  initial,
  onDone,
}: {
  readonly token: string;
  readonly initial: string;
  readonly onDone: (t: Tracking) => void;
}) {
  const [text, setText] = useState(initial);
  const [error, setError] = useState<string | undefined>();
  const [busy, setBusy] = useState(false);
  return (
    <>
      <textarea
        value={text}
        onChange={(e) => setText(e.target.value)}
        maxLength={300}
        rows={3}
        placeholder="Leave with the security guard at Gate 2"
        className="rounded-button border border-outline-variant p-gutter-lg text-body outline-none focus:border-primary"
      />
      {error && <p className="text-small text-on-rose">{error}</p>}
      <SheetButton
        busy={busy}
        onClick={async () => {
          setBusy(true);
          const result = await saveInstructions(token, text);
          setBusy(false);
          if ("ok" in result) onDone(result.ok);
          else setError(result.error);
        }}
      >
        Save
      </SheetButton>
    </>
  );
}

const ISSUES = [
  { kind: "DAMAGED", label: "Item damaged", icon: "M12 2 1 21h22L12 2zm1 15h-2v-2h2v2zm0-4h-2V9h2v4z" },
  {
    kind: "MISSING",
    label: "Item missing",
    icon: "M19 3H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V5a2 2 0 0 0-2-2zm-7 14h-.01M12 7v6",
  },
  {
    kind: "WRONG_ITEM",
    label: "Wrong item",
    icon: "M19 6.41 17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z",
  },
  {
    kind: "LATE",
    label: "Delivery late",
    icon: "M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm1 11h-4V7h2v4h2v2z",
  },
] as const;

function IssueForm({ token, onDone }: { readonly token: string; readonly onDone: (t: Tracking) => void }) {
  const [kind, setKind] = useState<string | undefined>();
  const [photo, setPhoto] = useState<File | undefined>();
  const [error, setError] = useState<string | undefined>();
  const [busy, setBusy] = useState(false);
  return (
    <>
      <div className="flex flex-col gap-gutter-sm">
        {ISSUES.map((issue) => (
          <button
            key={issue.kind}
            type="button"
            onClick={() => setKind(issue.kind)}
            aria-pressed={kind === issue.kind}
            className={`flex h-14 items-center gap-gutter-md rounded-button border-2 px-gutter-lg text-left text-body ${kind === issue.kind ? "border-primary bg-primary-tint" : "border-outline"}`}
          >
            <svg
              aria-hidden="true"
              viewBox="0 0 24 24"
              className="h-5 w-5 fill-current text-on-surface-variant"
            >
              <path d={issue.icon} />
            </svg>
            {issue.label}
          </button>
        ))}
      </div>
      {kind && kind !== "LATE" && (
        <label className="flex h-20 cursor-pointer items-center justify-center gap-gutter-sm rounded-button border-2 border-dashed border-outline-variant text-small text-on-surface-variant">
          <input
            type="file"
            accept="image/*"
            capture="environment"
            className="sr-only"
            onChange={(e) => setPhoto(e.target.files?.[0])}
          />
          {photo ? `Photo added: ${photo.name}` : "Add a photo"}
        </label>
      )}
      {error && <p className="text-small text-on-rose">{error}</p>}
      <SheetButton
        busy={busy}
        disabled={!kind}
        onClick={async () => {
          if (!kind) return;
          setBusy(true);
          const form = new FormData();
          form.set("kind", kind);
          if (photo) form.set("photo", photo);
          const result = await reportIssue(token, form);
          setBusy(false);
          if ("ok" in result) onDone(result.ok);
          else setError(result.error);
        }}
      >
        Send
      </SheetButton>
    </>
  );
}

function SheetButton({
  children,
  onClick,
  busy,
  disabled,
}: {
  readonly children: ReactNode;
  readonly onClick: () => Promise<void>;
  readonly busy: boolean;
  readonly disabled?: boolean;
}) {
  return (
    <button
      type="button"
      disabled={busy || disabled}
      onClick={() => void onClick()}
      className="flex h-13 w-full items-center justify-center rounded-button bg-primary text-body font-semibold text-on-primary disabled:opacity-50"
    >
      {busy ? "Sending…" : children}
    </button>
  );
}
