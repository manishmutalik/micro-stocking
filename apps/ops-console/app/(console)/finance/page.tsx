/**
 * Route `/finance`: brand statements and payouts, stockist pay for `?month=YYYY-MM` (last month by
 * default) and the billing switches of the current city.
 *
 * App: Ops console. Rules: PAY-04, PAY-05, OPS-02.
 */
import { FinanceScreen } from "@/features/finance/FinanceScreen";
import { currentCity } from "@/features/shared-city";
import { backend, errorMessage, signInAgainIfUnauthorised } from "@/lib/session";

export const dynamic = "force-dynamic";

/** The month `back` months before now in `timezone`, as `YYYY-MM`. */
function monthIn(timezone: string, back: number): string {
  const [year = 0, month = 1] = new Date()
    .toLocaleDateString("en-CA", { timeZone: timezone })
    .split("-")
    .map(Number);
  return new Date(Date.UTC(year, month - 1 - back, 1)).toISOString().slice(0, 7);
}

/** The finance page. */
export default async function FinancePage({
  searchParams,
}: {
  readonly searchParams: Promise<{ month?: string }>;
}) {
  const city = await currentCity();
  if (!city) throw new Error("No city is set up yet.");
  const currentMonth = monthIn(city.timezone, 0);
  const asked = (await searchParams).month;
  const valid = asked !== undefined && /^\d{4}-(0[1-9]|1[0-2])$/.test(asked) && asked <= currentMonth;
  const month = valid ? asked : monthIn(city.timezone, 1);
  const api = await backend();
  const [overview, earnings, settings] = await Promise.all([
    api.GET("/api/v1/finance", { params: { query: { cityId: city.id } }, cache: "no-store" }),
    api.GET("/api/v1/finance/stockist-earnings", {
      params: { query: { cityId: city.id, month } },
      cache: "no-store",
    }),
    api.GET("/api/v1/settings", { cache: "no-store" }),
  ]);
  signInAgainIfUnauthorised(overview.response);
  if (!overview.data) {
    throw new Error(errorMessage((overview as { error?: unknown }).error, "Could not load finance."));
  }
  return (
    <FinanceScreen
      cityId={city.id}
      timezone={city.timezone}
      overview={overview.data}
      earnings={earnings.data ?? []}
      settings={settings.data ?? []}
      month={month}
      currentMonth={currentMonth}
    />
  );
}
