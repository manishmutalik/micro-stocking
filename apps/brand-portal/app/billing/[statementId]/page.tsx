/**
 * Route `/billing/[statementId]`: one weekly statement with its fee invoice and orders, laid out to print
 * or save as PDF.
 *
 * Feature: billing. App: Brand portal. Rules: BRP-01 (own brand only), PAY-02, PAY-04.
 */
import { Card, formatInr } from "@microstock/ui";
import Link from "next/link";
import { notFound } from "next/navigation";
import { formatDay, outcomeLine } from "@/features/billing/format";
import { StatementLines } from "@/features/billing/StatementLines";
import { signedInBrand } from "@/features/stock/brand";
import { PrintButton } from "@/features/stock/PrintButton";

export const dynamic = "force-dynamic";

const cell = "py-gutter-xs text-right tabular-nums";

/** The printable statement. */
export default async function StatementPage({
  params,
}: {
  readonly params: Promise<{ statementId: string }>;
}) {
  const { statementId } = await params;
  const { api, brand } = await signedInBrand();
  const { data: detail } = await api.GET("/api/v1/brands/{brandId}/statements/{statementId}", {
    params: { path: { brandId: brand.id, statementId } },
    cache: "no-store",
  });
  if (!detail) notFound();
  const { statement, orders } = detail;
  const invoice = statement.invoice;
  return (
    <main className="mx-auto flex max-w-4xl flex-col gap-gutter-xl p-card-pad md:p-desktop-pad">
      <header className="flex flex-wrap items-center justify-between gap-gutter-md">
        <div className="flex flex-col gap-gutter-xs">
          <Link href="/billing" className="text-small text-on-surface-variant underline print:hidden">
            ← Billing
          </Link>
          <h1 className="text-display">Statement, {statement.period}</h1>
          <p className="text-small text-on-surface-variant">
            {detail.legalName}
            {detail.gstin ? ` · GSTIN ${detail.gstin}` : ""} · {outcomeLine(statement)}
          </p>
        </div>
        <PrintButton label="Print or save as PDF" />
      </header>
      <Card>
        <StatementLines statement={statement} netLabel={statement.netPaise >= 0 ? "Net payout" : "You owe"} />
      </Card>
      {invoice ? (
        <Card className="flex flex-col gap-gutter-sm">
          <h2 className="text-heading">Invoice {invoice.number}</h2>
          <p className="text-small text-on-surface-variant">
            Micro Stockist fees for {statement.period}, dated {formatDay(invoice.issuedOn)}.{" "}
            {statement.status === "DUE" || statement.status === "RECEIVED"
              ? ""
              : "Already taken off the statement above, so there is nothing more to pay."}
          </p>
          <dl className="flex flex-col gap-gutter-xs text-small">
            <div className="flex justify-between">
              <dt>Fees</dt>
              <dd className="tabular-nums">{formatInr(invoice.feesPaise)}</dd>
            </div>
            {invoice.gstPaise > 0 ? (
              <div className="flex justify-between">
                <dt>GST</dt>
                <dd className="tabular-nums">{formatInr(invoice.gstPaise)}</dd>
              </div>
            ) : null}
            <div className="flex justify-between font-semibold">
              <dt>Invoice total</dt>
              <dd className="tabular-nums">{formatInr(invoice.totalPaise)}</dd>
            </div>
          </dl>
        </Card>
      ) : null}
      <Card className="flex flex-col gap-gutter-md overflow-x-auto">
        <h2 className="text-heading">Orders</h2>
        {orders.length === 0 ? (
          <p className="text-small text-on-surface-variant">No orders were delivered this week.</p>
        ) : (
          <table className="w-full text-small">
            <thead className="text-caption text-on-surface-variant">
              <tr>
                <th className="text-left font-normal">Order</th>
                <th className="text-left font-normal">Date</th>
                <th className="text-right font-normal">Collected</th>
                <th className="text-right font-normal">Refunds</th>
                <th className="text-right font-normal">Fees</th>
                <th className="text-right font-normal">Net</th>
              </tr>
            </thead>
            <tbody>
              {orders.map((o) => (
                <tr key={`${o.orderId}-${o.note}-${o.date}`} className="border-t border-outline-variant">
                  <td className="py-gutter-xs">{o.note}</td>
                  <td>{formatDay(o.date)}</td>
                  <td className={cell}>{formatInr(o.collectedPaise)}</td>
                  <td className={cell}>{formatInr(o.refundsPaise)}</td>
                  <td className={cell}>{formatInr(o.feesPaise)}</td>
                  <td className={`${cell} font-semibold`}>{formatInr(o.netPaise)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </Card>
    </main>
  );
}
