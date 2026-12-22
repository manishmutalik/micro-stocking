/**
 * Earnings (design K6): what a month pays and why, and the two scores behind the bonus. Opens on the
 * running month; arrows go back as far as the first month. The last copy of each month stays on the phone.
 *
 * Feature: earnings. App: Stockist app. Rules: PAY-05, RPT-01, STK-01 (readable offline), STK-02.
 */
import { useEffect, useState } from "react";
import { Pressable, ScrollView, StyleSheet, Text, View } from "react-native";
import { theme } from "../../theme";
import { api, messageOf } from "../apply/session";
import { Card, ErrorText, Pill, text } from "../apply/ui";
import { BackLink } from "../receive/ReceiveScreen";
import type { StockStrings } from "../stock/strings";
import { cache, type EarningsMonth, type StockistSession } from "../sync/cache";
import type { EarningsStrings } from "./strings";

/** Props for {@link EarningsScreen}. */
export interface EarningsScreenProps {
  readonly session: StockistSession;
  readonly t: StockStrings;
  readonly e: EarningsStrings;
  readonly onBack: () => void;
}

/** This month in India, as `YYYY-MM`. */
function thisMonth(): string {
  return new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Kolkata", year: "numeric", month: "2-digit" })
    .format(new Date())
    .slice(0, 7);
}

function shift(month: string, by: number): string {
  const [year = 0, m = 1] = month.split("-").map(Number);
  return new Date(Date.UTC(year, m - 1 + by, 1)).toISOString().slice(0, 7);
}

const rupees = (paise: number) => {
  const amount = (Math.abs(paise) / 100).toLocaleString("en-IN", {
    minimumFractionDigits: paise % 100 === 0 ? 0 : 2,
    maximumFractionDigits: 2,
  });
  return `${paise < 0 ? "−" : ""}₹${amount}`;
};
const percent = (bps: number) => `${bps / 100}%`;
// Scores show whole percent, rounded down so a score never looks better than it counts.
const score = (bps?: number | null) =>
  bps === null || bps === undefined ? undefined : `${Math.floor(bps / 100)}%`;

/** The earnings screen. */
export function EarningsScreen({ session, t, e, onBack }: EarningsScreenProps) {
  const current = thisMonth();
  const [month, setMonth] = useState(current);
  const [data, setData] = useState<EarningsMonth>();
  const [offline, setOffline] = useState(false);
  const [error, setError] = useState<string>();

  useEffect(() => {
    let open = true;
    void load(session, month).then((r) => {
      if (!open) return;
      setData(r.data);
      setOffline(r.offline);
      setError(r.refused === undefined ? undefined : messageOf(r.refused, t.error));
    });
    return () => {
      open = false;
    };
  }, [session, month, t]);

  // While the next month loads, the old one's numbers are not shown under the new name.
  const shown = data?.month === month ? data : undefined;
  const name = new Date(`${month}-01T00:00:00Z`).toLocaleDateString(e.locale, {
    month: "long",
    year: "numeric",
    timeZone: "UTC",
  });
  return (
    <ScrollView style={styles.screen} contentContainerStyle={styles.content}>
      <BackLink label={t.back} onPress={onBack} />
      <View style={styles.months}>
        <Arrow
          label={e.previous}
          symbol="‹"
          disabled={!data || month <= data.firstMonth}
          onPress={() => setMonth(shift(month, -1))}
        />
        <Text style={[text.title, styles.month]}>{e.monthTitle(name)}</Text>
        <Arrow
          label={e.next}
          symbol="›"
          disabled={month >= current}
          onPress={() => setMonth(shift(month, 1))}
        />
      </View>
      {offline ? <Text style={text.muted}>{e.savedCopy}</Text> : null}
      <ErrorText text={error} />
      {shown ? <Month data={shown} e={e} running={month === current} /> : null}
    </ScrollView>
  );
}

function Month({
  data,
  e,
  running,
}: {
  readonly data: EarningsMonth;
  readonly e: EarningsStrings;
  readonly running: boolean;
}) {
  const day = (iso: string) =>
    new Date(iso).toLocaleDateString(e.locale, { day: "numeric", month: "long", timeZone: "Asia/Kolkata" });
  const label: Record<string, string> = {
    RETAINER: e.retainer,
    ORDERS: e.orders(data.packedOrders, rupees(data.perOrderPaise)),
    ACCURACY_BONUS: e.bonus(data.packedOrders, rupees(data.bonusPerOrderPaise)),
    STORAGE: e.storage(data.unitsStored),
    GUARANTEE_TOP_UP: e.topUp,
  };
  const counted = data.accuracyBps !== null && data.accuracyBps !== undefined;
  return (
    <>
      <View style={styles.net}>
        <Text style={styles.netLabel}>{running ? e.soFar : e.netPay}</Text>
        <Text style={styles.netAmount}>{rupees(data.netPaise)}</Text>
        <Text style={styles.netLabel}>
          {data.status === "PAID" && data.paidAt
            ? e.paidOn(day(data.paidAt))
            : data.status === "ESTIMATE"
              ? e.estimate
              : e.onItsWay}
        </Text>
      </View>
      <Card>
        {data.lines.map((line) => (
          <Row key={line.line} label={label[line.line] ?? line.line} amount={rupees(line.amountPaise)} />
        ))}
        <Row label={e.tds(percent(data.tdsBps))} amount={rupees(-data.tdsPaise)} />
      </Card>
      <View style={styles.scores}>
        <Score label={e.accuracy} value={score(data.accuracyBps) ?? e.noScore} />
        <Score label={e.onTime} value={score(data.onTimeBps) ?? e.noScore} />
      </View>
      {data.bonusEarned ? (
        <Pill tone="sage" label={e.bonusEarned} />
      ) : (
        <Text style={text.body}>
          {running && !counted
            ? e.countNeeded
            : e.bonusNeeds(percent(data.minAccuracyBps), percent(data.minOnTimeBps))}
        </Text>
      )}
    </>
  );
}

function Arrow({
  label,
  symbol,
  disabled,
  onPress,
}: {
  readonly label: string;
  readonly symbol: string;
  readonly disabled: boolean;
  readonly onPress: () => void;
}) {
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={label}
      accessibilityState={{ disabled }}
      disabled={disabled}
      onPress={onPress}
      style={[styles.arrow, disabled && styles.arrowOff]}
    >
      <Text style={styles.arrowText}>{symbol}</Text>
    </Pressable>
  );
}

function Row({ label, amount }: { readonly label: string; readonly amount: string }) {
  return (
    <View style={styles.row}>
      <Text style={[text.body, styles.rowLabel]}>{label}</Text>
      <Text style={[text.body, styles.amount]}>{amount}</Text>
    </View>
  );
}

function Score({ label, value }: { readonly label: string; readonly value: string }) {
  return (
    <View style={styles.score}>
      <Text style={styles.scoreValue}>{value}</Text>
      <Text style={text.muted}>{label}</Text>
    </View>
  );
}

interface Loaded {
  readonly data?: EarningsMonth;
  readonly offline: boolean;
  readonly refused?: unknown;
}

/** One month from the backend, or its saved copy when there is no internet. */
async function load(session: StockistSession, month: string): Promise<Loaded> {
  const result = await api(session.token)
    .GET("/api/v1/stockists/{stockistId}/earnings", {
      params: { path: { stockistId: session.stockistId }, query: { month } },
    })
    .catch(() => undefined);
  if (!result) return { data: await cache.earnings(session.stockistId, month), offline: true };
  if (!result.data) return { offline: false, refused: (result as { error?: unknown }).error ?? null };
  await cache.saveEarnings(result.data);
  return { data: result.data, offline: false };
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: theme.color.surface },
  content: {
    padding: theme.size.pad,
    paddingTop: 48,
    gap: 16,
    maxWidth: 560,
    width: "100%",
    alignSelf: "center",
  },
  months: { flexDirection: "row", alignItems: "center", gap: 8 },
  month: { flex: 1, textAlign: "center" },
  arrow: {
    width: theme.size.touchTarget,
    height: theme.size.touchTarget,
    borderRadius: theme.size.radiusButton,
    borderWidth: 1,
    borderColor: theme.color.outline,
    backgroundColor: theme.color.card,
    alignItems: "center",
    justifyContent: "center",
  },
  arrowOff: { opacity: 0.3 },
  arrowText: { fontSize: 32, lineHeight: 36, color: theme.color.text },
  net: {
    padding: theme.size.pad,
    borderRadius: theme.size.radiusCard,
    backgroundColor: theme.color.primaryTint,
    alignItems: "center",
    gap: 4,
  },
  netLabel: { fontSize: 16, lineHeight: 24, color: theme.color.onPrimary, textAlign: "center" },
  netAmount: { fontSize: 40, lineHeight: 48, fontWeight: "700", color: theme.color.onPrimary },
  row: { flexDirection: "row", justifyContent: "space-between", gap: 12 },
  rowLabel: { flex: 1 },
  amount: { fontWeight: "600" },
  scores: { flexDirection: "row", gap: 12 },
  score: {
    flex: 1,
    padding: theme.size.pad,
    borderRadius: theme.size.radiusCard,
    borderWidth: 1,
    borderColor: theme.color.outline,
    backgroundColor: theme.color.card,
    gap: 4,
  },
  scoreValue: { fontSize: 28, lineHeight: 36, fontWeight: "700", color: theme.color.text },
});
