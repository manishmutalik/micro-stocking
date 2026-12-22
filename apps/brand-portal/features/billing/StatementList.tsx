/**
 * Weekly statements, newest first; each opens to its breakdown (design B6).
 *
 * Feature: billing. App: Brand portal. Rules: PAY-04.
 */
import { formatInr, StatusBadge } from "@microstock/ui";
import Link from "next/link";
import { outcomeLine, statementBadge, type Statement } from "./format";
import { StatementLines } from "./StatementLines";

const columns = "grid grid-cols-2 items-center gap-gutter-sm md:grid-cols-[2fr_1fr_1fr_1fr]";

/** The statements table. `collects` hides the sales column when the brand collects its own payments. */
export function StatementList({
  statements,
  collects,
}: {
  readonly statements: readonly Statement[];
  readonly collects: boolean;
}) {
  if (statements.length === 0) {
    return (
      <p className="text-small text-on-surface-variant">
        No statements yet. The first one comes on the Monday after your first week with an order or a fee.
      </p>
    );
  }
  return (
    <div className="flex flex-col">
      <div className={`${columns} hidden pb-gutter-sm text-caption text-on-surface-variant md:grid`}>
        <span>Week</span>
        <span className="text-right">{collects ? "Collected" : "Our fees"}</span>
        <span className="text-right">{collects ? "Net payout" : "To pay"}</span>
        <span className="text-right">Status</span>
      </div>
      {statements.map((s, index) => (
        <details key={s.id} open={index === 0} className="border-t border-outline py-gutter-md">
          <summary className={`${columns} cursor-pointer list-none`}>
            <span className="flex flex-col">
              <span className="text-small font-semibold">{s.period}</span>
              <span className="text-caption text-on-surface-variant">
                {s.orderCount} {s.orderCount === 1 ? "order" : "orders"} · {outcomeLine(s)}
              </span>
            </span>
            <span className="hidden text-right text-small tabular-nums md:block">
              {formatInr(collects ? s.collectedPaise : -s.feesPaise)}
            </span>
            <span className="text-right text-small font-semibold tabular-nums">
              {formatInr(collects ? s.netPaise : -s.netPaise)}
            </span>
            <span className="flex md:justify-end">
              <StatusBadge {...statementBadge(s.status)} />
            </span>
          </summary>
          <div className="mt-gutter-md flex flex-col gap-gutter-md rounded-button bg-surface-container-low p-gutter-md">
            <StatementLines statement={s} netLabel={s.netPaise >= 0 ? "Net payout" : "You owe"} />
            <Link href={`/billing/${s.id}`} className="text-small font-semibold text-on-primary underline">
              {s.invoice ? `Statement and invoice ${s.invoice.number}` : "Statement"} (print or save as PDF)
            </Link>
          </div>
        </details>
      ))}
    </div>
  );
}
