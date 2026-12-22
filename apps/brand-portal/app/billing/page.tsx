/**
 * Route `/billing` (design B6): the brand's plan, the week so far, and its weekly statements.
 *
 * Feature: billing. App: Brand portal. Rules: BRP-01 (own brand only), BRP-02 (plan change), PAY-03,
 * PAY-04, PAY-07 (payout or invoice, by who collects the payments).
 */
import { Card, formatInr, StatusBadge } from "@microstock/ui";
import { ChangePlanForm } from "@/features/billing/ChangePlanForm";
import { formatDay } from "@/features/billing/format";
import { StatementLines } from "@/features/billing/StatementLines";
import { StatementList } from "@/features/billing/StatementList";
import { monthlyPrice, planCopy } from "@/features/onboarding/plans";
import { BrandNav } from "@/features/shell/BrandNav";
import { signedInBrand } from "@/features/stock/brand";

export const dynamic = "force-dynamic";

/** The billing page. */
export default async function BillingPage() {
  const { api, brand } = await signedInBrand();
  const [{ data: billing }, { data: plans }] = await Promise.all([
    api.GET("/api/v1/brands/{brandId}/statements", {
      params: { path: { brandId: brand.id } },
      cache: "no-store",
    }),
    api.GET("/api/v1/plans", { cache: "no-store" }),
  ]);
  if (!billing) throw new Error("Billing could not be loaded. Please refresh.");
  const fulfil = plans?.find((p) => p.plan === "FULFIL");
  // The page follows the plan and the change the catalogue knows about, which is there at once.
  const nextPlan = brand.pendingPlan ?? billing.nextPlan;
  const nextPlanFrom = brand.pendingPlanFrom ?? billing.nextPlanFrom;
  const account = billing.bankAccountLast4 ? ` to your bank account ending ${billing.bankAccountLast4}` : "";
  return (
    <main className="mx-auto flex max-w-5xl flex-col gap-gutter-xl p-card-pad md:p-desktop-pad">
      <BrandNav brandName={brand.displayName} plan={brand.plan} current="billing" verified />
      <header className="flex flex-col gap-gutter-xs">
        <h1 className="text-display">{billing.networkCollects ? "Billing & payouts" : "Billing"}</h1>
        <p className="text-small text-on-surface-variant">
          {billing.networkCollects
            ? `We collect your customers' payments and pay you every week${account}.`
            : "Your customers pay you directly. We invoice our fees every week."}
        </p>
      </header>
      <Card className="flex flex-wrap items-start justify-between gap-gutter-md">
        <div className="flex flex-col gap-gutter-xs">
          <div className="flex flex-wrap items-center gap-gutter-sm">
            <h2 className="text-heading">
              {planCopy[billing.plan].name} · {formatInr(billing.monthlyFeePaise)}/month
            </h2>
            <StatusBadge status="delivered" label="Active" />
          </div>
          <p className="text-small text-on-surface-variant">
            {billing.freeUntil ? `Free until ${formatDay(billing.freeUntil)}. ` : ""}
            {billing.nextPlanFeeOn ? `Next monthly fee on ${formatDay(billing.nextPlanFeeOn)}.` : ""}
          </p>
          {nextPlan && nextPlanFrom ? (
            <p className="text-small">
              Moving to {planCopy[nextPlan].name} on {formatDay(nextPlanFrom)}.
            </p>
          ) : null}
        </div>
        {billing.plan === "STOREFRONT" && !nextPlan && fulfil ? (
          <ChangePlanForm fulfilPrice={monthlyPrice(fulfil)} />
        ) : null}
      </Card>
      <Card className="flex flex-col gap-gutter-md">
        <div className="flex flex-col gap-gutter-xs">
          <h2 className="text-heading">This week so far</h2>
          <p className="text-small text-on-surface-variant">
            {billing.current.period} · {billing.current.orderCount} delivered{" "}
            {billing.current.orderCount === 1 ? "order" : "orders"}. The monthly fee and storage are added
            when the week closes.
          </p>
        </div>
        <StatementLines statement={billing.current} netLabel="So far" />
      </Card>
      <Card className="flex flex-col gap-gutter-md">
        <h2 className="text-heading">Weekly statements</h2>
        <StatementList statements={billing.statements} collects={billing.networkCollects} />
      </Card>
    </main>
  );
}
