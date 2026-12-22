/**
 * Finance: brand statements and payouts, stockist pay by month, the billing switches, and the check that
 * the ledger balances. Every amount is added up by the backend.
 *
 * Feature: finance. App: Ops console. Rules: PAY-01, PAY-04, PAY-05, PAY-07, OPS-01, OPS-02, RPT-01.
 */
import type { components } from "@microstock/api-client";
import { Card, formatInr, StatusBadge, type StatusBadgeProps } from "@microstock/ui";
import Link from "next/link";
import { InvoiceReceivedForm, RunPayoutsForm, SwitchForm } from "./forms";

type Schemas = components["schemas"];

/** Props for {@link FinanceScreen}. */
export interface FinanceScreenProps {
  readonly cityId: string;
  readonly timezone: string;
  readonly overview: Schemas["FinanceOverview"];
  readonly earnings: readonly Schemas["EarningsView"][];
  readonly settings: readonly Schemas["SettingView"][];
  /** The month of `earnings`, as `YYYY-MM`. */
  readonly month: string;
  /** The running month, which can't be paid yet. */
  readonly currentMonth: string;
}

const badges: Record<string, StatusBadgeProps> = {
  SCHEDULED: { status: "assigned", label: "Payout scheduled" },
  PAID: { status: "delivered", label: "Paid" },
  DUE: { status: "low_stock", label: "Brand owes us" },
  RECEIVED: { status: "delivered", label: "Received" },
  CARRIED: { status: "placed", label: "Carried over" },
  NIL: { status: "placed", label: "Settled" },
  ESTIMATE: { status: "assigned", label: "Estimate" },
  FINAL: { status: "low_stock", label: "Not sent yet" },
};

function Badge({ status }: { readonly status: string }) {
  return <StatusBadge {...(badges[status] ?? { status: "placed", label: status })} />;
}

function shiftMonth(month: string, by: number): string {
  const [year = 0, m = 1] = month.split("-").map(Number);
  return new Date(Date.UTC(year, m - 1 + by, 1)).toISOString().slice(0, 7);
}

function monthName(month: string): string {
  return new Date(`${month}-01T00:00:00Z`).toLocaleDateString("en-IN", {
    month: "long",
    year: "numeric",
    timeZone: "UTC",
  });
}

const percent = (bps?: number | null) =>
  bps === null || bps === undefined ? "–" : `${Math.floor(bps / 10) / 10}%`;
const th = "py-gutter-xs text-right font-normal";
const td = "py-gutter-sm text-right tabular-nums";

/** The page. */
export function FinanceScreen(props: FinanceScreenProps) {
  const { overview, cityId, timezone } = props;
  const day = (iso: string) =>
    new Date(iso).toLocaleDateString("en-IN", { day: "numeric", month: "short", timeZone: timezone });
  return (
    <main className="flex flex-col gap-gutter-xl p-gutter-xl md:p-desktop-pad">
      <header className="flex flex-col gap-gutter-xs">
        <h1 className="text-title">Finance</h1>
        <p className="text-small text-on-surface-variant">
          Statements close every Monday. Payouts go out only when an admin runs them.
        </p>
      </header>
      <section aria-label="Summary" className="grid grid-cols-2 gap-gutter-md md:grid-cols-4">
        <Figure
          label={`Brand payouts due now (${overview.dueNowCount})`}
          value={formatInr(overview.dueNowPaise)}
        />
        <Figure label="All scheduled brand payouts" value={formatInr(overview.scheduledPaise)} />
        <Figure label="Invoices brands owe us" value={formatInr(overview.owedByBrandsPaise)} />
        <Card className="flex flex-col gap-gutter-xs">
          <p className="text-caption text-on-surface-variant">Ledger</p>
          <StatusBadge
            status={overview.ledgerBalanced ? "delivered" : "failed"}
            label={overview.ledgerBalanced ? "Balances" : "Does not balance"}
          />
        </Card>
      </section>
      <Card className="flex flex-col gap-gutter-md overflow-x-auto">
        <h2 className="text-heading">Brand statements</h2>
        <RunPayoutsForm
          cityId={cityId}
          kind="BRANDS"
          label={overview.dueNowCount === 0 ? "Nothing due" : `Pay ${overview.dueNowCount} due`}
          disabled={overview.dueNowCount === 0}
        />
        <Statements statements={overview.statements} day={day} />
      </Card>
      <Earnings {...props} />
      <section className="grid items-start gap-gutter-xl xl:grid-cols-2">
        <Switches settings={props.settings} />
        <div className="flex flex-col gap-gutter-xl">
          <Runs runs={overview.runs} day={day} />
          <Accounts accounts={overview.accounts} />
        </div>
      </section>
    </main>
  );
}

function Figure({ label, value }: { readonly label: string; readonly value: string }) {
  return (
    <Card>
      <p className="text-caption text-on-surface-variant">{label}</p>
      <p className="text-title tabular-nums">{value}</p>
    </Card>
  );
}

function Statements({
  statements,
  day,
}: {
  readonly statements: readonly Schemas["StatementView"][];
  readonly day: (iso: string) => string;
}) {
  if (statements.length === 0) {
    return <p className="text-small text-on-surface-variant">No statement has been issued yet.</p>;
  }
  return (
    <table className="w-full min-w-3xl text-small">
      <thead className="text-caption text-on-surface-variant">
        <tr>
          <th className="py-gutter-xs text-left font-normal">Brand and week</th>
          <th className={th}>Orders</th>
          <th className={th}>Collected</th>
          <th className={th}>Refunds</th>
          <th className={th}>Fees</th>
          <th className={th}>Taxes</th>
          <th className={th}>Net</th>
          <th className="py-gutter-xs pl-gutter-lg text-left font-normal">Status</th>
        </tr>
      </thead>
      <tbody>
        {statements.map((s) => (
          <tr key={s.id} className="border-t border-outline-variant">
            <td className="py-gutter-sm">
              <span className="font-semibold">{s.brandName}</span>
              <span className="block text-caption text-on-surface-variant">{s.period}</span>
            </td>
            <td className={td}>{s.orderCount}</td>
            <td className={td}>{formatInr(s.collectedPaise)}</td>
            <td className={td}>{formatInr(s.refundsPaise)}</td>
            <td className={td}>{formatInr(s.feesPaise)}</td>
            <td className={td}>{formatInr(s.taxesPaise)}</td>
            <td className={`${td} font-semibold`}>
              {formatInr(s.netPaise)}
              {s.openingPaise !== 0 ? (
                <span className="block text-caption font-normal text-on-surface-variant">
                  incl. {formatInr(s.openingPaise)} carried
                </span>
              ) : null}
            </td>
            <td className="py-gutter-sm pl-gutter-lg">
              <div className="flex flex-wrap items-center gap-gutter-sm">
                <Badge status={s.status} />
                {s.status === "SCHEDULED" && s.dueOn ? (
                  <span className="text-caption text-on-surface-variant">{day(s.dueOn)}</span>
                ) : null}
                {s.status === "DUE" && s.id ? <InvoiceReceivedForm statementId={s.id} /> : null}
              </div>
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}

function Earnings({ earnings, month, currentMonth, cityId }: FinanceScreenProps) {
  const running = month === currentMonth;
  const unpaid = earnings.filter((e) => e.status !== "PAID" && e.netPaise > 0).length;
  const line = (e: Schemas["EarningsView"], key: string) =>
    formatInr(e.lines.find((l) => l.line === key)?.amountPaise ?? 0);
  return (
    <Card className="flex flex-col gap-gutter-md overflow-x-auto">
      <div className="flex flex-wrap items-center justify-between gap-gutter-md">
        <h2 className="text-heading">Stockist pay, {monthName(month)}</h2>
        <nav aria-label="Month" className="flex gap-gutter-md text-small">
          <Link href={`/finance?month=${shiftMonth(month, -1)}`} className="text-on-primary underline">
            ← {monthName(shiftMonth(month, -1))}
          </Link>
          {!running ? (
            <Link href={`/finance?month=${shiftMonth(month, 1)}`} className="text-on-primary underline">
              {monthName(shiftMonth(month, 1))} →
            </Link>
          ) : null}
        </nav>
      </div>
      {running ? (
        <p className="text-small text-on-surface-variant">
          An estimate until the month ends. It can be paid from the 1st.
        </p>
      ) : (
        <RunPayoutsForm
          key={month}
          cityId={cityId}
          kind="STOCKISTS"
          month={month}
          label={unpaid === 0 ? "Nothing to pay" : `Pay ${unpaid} stockist${unpaid === 1 ? "" : "s"}`}
          disabled={unpaid === 0}
        />
      )}
      {earnings.length === 0 ? (
        <p className="text-small text-on-surface-variant">No stockist was approved yet that month.</p>
      ) : (
        <table className="w-full min-w-3xl text-small">
          <thead className="text-caption text-on-surface-variant">
            <tr>
              <th className="py-gutter-xs text-left font-normal">Stockist</th>
              <th className={th}>Accuracy</th>
              <th className={th}>On time</th>
              <th className={th}>Retainer</th>
              <th className={th}>Orders</th>
              <th className={th}>Bonus</th>
              <th className={th}>Storage</th>
              <th className={th}>Top-up</th>
              <th className={th}>TDS</th>
              <th className={th}>Net</th>
              <th className="py-gutter-xs pl-gutter-lg text-left font-normal">Status</th>
            </tr>
          </thead>
          <tbody>
            {earnings.map((e) => (
              <tr key={e.stockistId} className="border-t border-outline-variant">
                <td className="py-gutter-sm">
                  <span className="font-semibold">{e.stockistName}</span>
                  <span className="block text-caption text-on-surface-variant">
                    {e.packedOrders} packed · {e.unitsStored} units stored
                  </span>
                </td>
                <td className={td}>{percent(e.accuracyBps)}</td>
                <td className={td}>{percent(e.onTimeBps)}</td>
                <td className={td}>{line(e, "RETAINER")}</td>
                <td className={td}>{line(e, "ORDERS")}</td>
                <td className={td}>{line(e, "ACCURACY_BONUS")}</td>
                <td className={td}>{line(e, "STORAGE")}</td>
                <td className={td}>{line(e, "GUARANTEE_TOP_UP")}</td>
                <td className={td}>{formatInr(-e.tdsPaise)}</td>
                <td className={`${td} font-semibold`}>{formatInr(e.netPaise)}</td>
                <td className="py-gutter-sm pl-gutter-lg">
                  <Badge status={e.status} />
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </Card>
  );
}

function Switches({ settings }: { readonly settings: readonly Schemas["SettingView"][] }) {
  const value = (key: string) => settings.find((s) => s.key === key && !s.cityId)?.value ?? undefined;
  return (
    <Card className="flex flex-col gap-gutter-md">
      <div className="flex flex-col gap-gutter-xs">
        <h2 className="text-heading">How billing works</h2>
        <p className="text-small text-on-surface-variant">
          Two decisions still open, as switches. Only an admin can change them. Statements already issued
          never change.
        </p>
      </div>
      <SwitchForm
        settingKey="payments.storefrontCollector"
        title="Who collects Storefront payments"
        help="Applies to new orders. Orders already placed keep the way they started."
        value={value("payments.storefrontCollector")}
        options={[
          { value: "NETWORK", label: "We collect, and pay brands every week" },
          { value: "BRAND", label: "Each brand collects, and we invoice our fees" },
        ]}
      />
      <SwitchForm
        settingKey="gst.ecommerceOperator"
        title="GST e-commerce operator"
        help="When on, tax collected at source is kept back from brand payouts. Check with your accountant first."
        value={value("gst.ecommerceOperator")}
        options={[
          { value: "OFF", label: "Off" },
          { value: "ON", label: "On, keep back tax collected at source" },
        ]}
      />
      <SwitchForm
        settingKey="gst.tcsPct"
        title="Rate of tax collected at source"
        help="Used only while the switch above is on. To be confirmed by your accountant."
        value={value("gst.tcsPct")}
      />
      <SwitchForm
        settingKey="gst.onFeesPct"
        title="GST on our own fees"
        help="Added to every statement's fees. Leave blank to add none."
        value={value("gst.onFeesPct")}
      />
    </Card>
  );
}

function Runs({
  runs,
  day,
}: {
  readonly runs: readonly Schemas["PayoutRunView"][];
  readonly day: (iso: string) => string;
}) {
  return (
    <Card className="flex flex-col gap-gutter-md">
      <h2 className="text-heading">Last payout runs</h2>
      {runs.length === 0 ? (
        <p className="text-small text-on-surface-variant">None yet.</p>
      ) : (
        <ul className="flex flex-col gap-gutter-sm text-small">
          {runs.map((r) => (
            <li key={r.id} className="flex justify-between gap-gutter-md">
              <span>
                {day(r.createdAt)} · {r.kind === "BRANDS" ? "Brands" : "Stockists"} · {r.period}
                <span className="block text-caption text-on-surface-variant">
                  {r.sentCount} sent{r.failedCount > 0 ? `, ${r.failedCount} failed` : ""} · {r.reason}
                </span>
              </span>
              <span className="tabular-nums">{formatInr(r.totalPaise)}</span>
            </li>
          ))}
        </ul>
      )}
    </Card>
  );
}

const accountNames: Record<string, string> = {
  GATEWAY: "Payment gateway account",
  BANK: "Bank (paid out, less received)",
  CUSTOMER_DEPOSITS: "Paid orders not delivered yet",
  BRAND_BALANCE: "Owed to brands, open weeks",
  BRAND_PAYOUTS_DUE: "Brand payouts scheduled",
  BRAND_RECEIVABLE: "Invoices brands owe us",
  COMMISSION_INCOME: "Commission earned",
  ORDER_FEE_INCOME: "Packing fees earned",
  DELIVERY_FEE_INCOME: "Delivery fees earned",
  STORAGE_INCOME: "Storage earned",
  PLAN_FEE_INCOME: "Plan fees earned",
  REFUND_COST: "Refunds we covered",
  STOCKIST_BALANCE: "Owed to stockists",
  STOCKIST_PAY_COST: "Stockist pay",
  GST_ON_FEES: "GST on our fees, to pay",
  GST_TCS: "GST collected at source, to pay",
  TDS_PAYABLE: "TDS to pay",
};

function Accounts({ accounts }: { readonly accounts: readonly Schemas["AccountBalanceView"][] }) {
  return (
    <Card className="flex flex-col gap-gutter-md">
      <div className="flex flex-col gap-gutter-xs">
        <h2 className="text-heading">Ledger accounts</h2>
        <p className="text-caption text-on-surface-variant">
          Money we hold or are owed is plus, money we owe or earned is minus. Together they make zero.
        </p>
      </div>
      <dl className="flex flex-col gap-gutter-xs text-small">
        {accounts.map((a) => (
          <div key={a.account} className="flex justify-between gap-gutter-md">
            <dt className="text-on-surface-variant">{accountNames[a.account] ?? a.account}</dt>
            <dd className="tabular-nums">{formatInr(a.balancePaise)}</dd>
          </div>
        ))}
      </dl>
    </Card>
  );
}
