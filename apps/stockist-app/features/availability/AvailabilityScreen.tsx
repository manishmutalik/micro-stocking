/**
 * Availability (design K5): the days and hours the stockist can pack, how many orders they can take
 * per delivery slot, and leave. Dispatch only assigns orders inside these (DSP-01). Saving needs
 * internet; the screen says so when there is none.
 *
 * Feature: availability. App: Stockist app. Rules: DSP-01, STK-02.
 */
import type { components } from "@microstock/api-client";
import { useEffect, useState } from "react";
import { Pressable, ScrollView, StyleSheet, Text, View } from "react-native";
import { theme } from "../../theme";
import { api, messageOf } from "../apply/session";
import { BigButton, Card, ErrorText, Field, text } from "../apply/ui";
import type { DispatchStrings } from "../dispatch/strings";
import { BackLink } from "../receive/ReceiveScreen";
import type { StockStrings } from "../stock/strings";
import type { StockistSession } from "../sync/cache";

type Day = components["schemas"]["AvailabilityInput"]["days"][number];
const DAYS: readonly Day[] = ["MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"];

/** Props for {@link AvailabilityScreen}. */
export interface AvailabilityScreenProps {
  readonly session: StockistSession;
  readonly t: StockStrings;
  readonly d: DispatchStrings;
  readonly onBack: () => void;
}

/** The availability form. */
export function AvailabilityScreen({ session, t, d, onBack }: AvailabilityScreenProps) {
  const [days, setDays] = useState<Day[]>([]);
  const [from, setFrom] = useState("09:00");
  const [until, setUntil] = useState("20:00");
  const [max, setMax] = useState("10");
  const [leaveFrom, setLeaveFrom] = useState("");
  const [leaveUntil, setLeaveUntil] = useState("");
  const [loaded, setLoaded] = useState(false);
  const [saved, setSaved] = useState(false);
  const [error, setError] = useState<string>();

  useEffect(() => {
    void api(session.token)
      .GET("/api/v1/stockists/{stockistId}/availability", {
        params: { path: { stockistId: session.stockistId } },
      })
      .then(({ data }) => {
        if (!data) return;
        setDays([...data.days]);
        setFrom(data.packFrom.slice(0, 5));
        setUntil(data.packUntil.slice(0, 5));
        setMax(String(data.maxOrdersPerSlot));
        setLeaveFrom(data.leaveFrom ?? "");
        setLeaveUntil(data.leaveUntil ?? "");
        setLoaded(true);
      })
      .catch(() => setError(d.needsInternet));
  }, [session, d]);

  async function save() {
    setSaved(false);
    const result = await api(session.token)
      .PUT("/api/v1/stockists/{stockistId}/availability", {
        params: { path: { stockistId: session.stockistId } },
        body: {
          days,
          packFrom: from,
          packUntil: until,
          maxOrdersPerSlot: Number.parseInt(max, 10) || 0,
          leaveFrom: leaveFrom || undefined,
          leaveUntil: leaveUntil || undefined,
        },
      })
      .catch(() => undefined);
    if (!result) return setError(d.needsInternet);
    if (!result.data) return setError(messageOf(result.error as unknown, t.error));
    setError(undefined);
    setSaved(true);
  }

  function toggle(day: Day) {
    setDays(days.includes(day) ? days.filter((x) => x !== day) : [...days, day]);
  }

  return (
    <ScrollView
      style={styles.screen}
      contentContainerStyle={styles.content}
      keyboardShouldPersistTaps="handled"
    >
      <BackLink label={t.back} onPress={onBack} />
      <Text style={text.title}>{d.availabilityTitle}</Text>
      <Card>
        <Text style={text.muted}>{d.days}</Text>
        <View style={styles.days}>
          {DAYS.map((day, i) => {
            const on = days.includes(day);
            return (
              <Pressable
                key={day}
                accessibilityRole="checkbox"
                accessibilityState={{ checked: on }}
                accessibilityLabel={d.dayNames[i]}
                onPress={() => toggle(day)}
                style={[styles.day, on && styles.dayOn]}
              >
                <Text style={[styles.dayText, on && styles.dayTextOn]}>{d.dayNames[i]}</Text>
              </Pressable>
            );
          })}
        </View>
        <View style={styles.pair}>
          <View style={styles.half}>
            <Field label={d.packFrom} value={from} onChangeText={setFrom} />
          </View>
          <View style={styles.half}>
            <Field label={d.packUntil} value={until} onChangeText={setUntil} />
          </View>
        </View>
        <Field label={d.maxOrders} value={max} onChangeText={setMax} keyboardType="number-pad" />
      </Card>
      <Card>
        <Field label={d.leaveFrom} value={leaveFrom} onChangeText={setLeaveFrom} placeholder="2026-12-31" />
        <Field
          label={d.leaveUntil}
          value={leaveUntil}
          onChangeText={setLeaveUntil}
          placeholder="2027-01-02"
        />
      </Card>
      <ErrorText text={error} />
      {saved ? <Text style={text.body}>✓ {d.saved}</Text> : null}
      <BigButton label={d.save} disabled={!loaded} onPress={() => void save()} />
    </ScrollView>
  );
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
  days: { flexDirection: "row", flexWrap: "wrap", gap: 8 },
  day: {
    minWidth: 64,
    minHeight: theme.size.touchTarget,
    paddingHorizontal: 12,
    borderRadius: theme.size.radiusButton,
    borderWidth: 1,
    borderColor: theme.color.outline,
    alignItems: "center",
    justifyContent: "center",
    backgroundColor: theme.color.card,
  },
  dayOn: { backgroundColor: theme.color.primaryTint, borderColor: theme.color.primary },
  dayText: { fontSize: theme.size.body, color: theme.color.text },
  dayTextOn: { color: theme.color.onPrimary, fontWeight: "600" },
  pair: { flexDirection: "row", gap: 12 },
  half: { flex: 1 },
});
