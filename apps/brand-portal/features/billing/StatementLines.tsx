/**
 * The lines of one statement, from sales down to the amount paid or owed.
 *
 * Feature: billing. App: Brand portal. Rules: PAY-04 (sales − fees − refunds = payout), PAY-02.
 */
import { formatInr } from "@microstock/ui";
import type { Statement } from "./format";

/** The breakdown of a statement; `netLabel` names its last line. */
export function StatementLines({
  statement,
  netLabel,
}: {
  readonly statement: Statement;
  readonly netLabel: string;
}) {
  return (
    <dl className="flex flex-col gap-gutter-xs text-small">
      {statement.openingPaise !== 0 ? (
        <Row label="Carried over from earlier weeks" paise={statement.openingPaise} />
      ) : null}
      {statement.lines.map((line) => (
        <Row key={line.line} label={line.label} paise={line.amountPaise} />
      ))}
      <div className="flex justify-between gap-gutter-md border-t border-outline pt-gutter-sm font-semibold">
        <dt>{netLabel}</dt>
        <dd className="tabular-nums">{formatInr(statement.netPaise)}</dd>
      </div>
    </dl>
  );
}

function Row({ label, paise }: { readonly label: string; readonly paise: number }) {
  return (
    <div className="flex justify-between gap-gutter-md">
      <dt className="text-on-surface-variant">{label}</dt>
      <dd className="tabular-nums">{formatInr(paise)}</dd>
    </div>
  );
}
