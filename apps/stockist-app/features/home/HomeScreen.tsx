/**
 * Home ("Today at a glance", K1 layout): orders to pack, the next pickup, deliveries waiting to be
 * received, the stock count, availability, earnings, and whether everything has uploaded. Shows the phone's saved
 * copy at once and refreshes it when online.
 *
 * Feature: home. App: Stockist app. Rules: STK-01 (works offline), STK-02 (large buttons, few words).
 */
import { useEffect, useState } from "react";
import { Pressable, ScrollView, StyleSheet, Text, View } from "react-native";
import { theme } from "../../theme";
import { api } from "../apply/session";
import { BigButton, Card, Pill, text } from "../apply/ui";
import { loadDispatch, timeOf } from "../dispatch/load";
import type { DispatchStrings } from "../dispatch/strings";
import type { EarningsStrings } from "../earnings/strings";
import type { StockStrings } from "../stock/strings";
import {
  cache,
  type Count,
  type Note,
  type PackOrder,
  type Pickup,
  type StockistSession,
} from "../sync/cache";
import type { Sync } from "../sync/useSync";

/** Screens that open from home. */
export type HomeTarget = "pack" | "handover" | "receive" | "count" | "availability" | "earnings";

/** Props for {@link HomeScreen}. */
export interface HomeScreenProps {
  readonly session: StockistSession;
  readonly t: StockStrings;
  readonly d: DispatchStrings;
  readonly e: EarningsStrings;
  readonly sync: Sync;
  readonly onOpen: (screen: HomeTarget) => void;
  readonly onSignOut: () => void;
}

/** The home screen. */
export function HomeScreen({ session, t, d, e, sync, onOpen, onSignOut }: HomeScreenProps) {
  const [notes, setNotes] = useState<Note[]>([]);
  const [toPack, setToPack] = useState<PackOrder[]>([]);
  const [pickup, setPickup] = useState<Pickup>();
  const [count, setCount] = useState<Count | null>(null);
  const [progress, setProgress] = useState(0);

  useEffect(() => {
    void refresh(session).then(({ notes: n, count: c }) => {
      setNotes(n);
      setCount(c);
      if (c) void cache.countProgress(c.id).then((p) => setProgress(Object.keys(p).length));
    });
    void loadDispatch(session).then((r) => {
      setToPack(r.toPack);
      setPickup(r.pickups.find((p) => p.status !== "PICKED_UP"));
    });
  }, [session, sync.jobs.length]);

  const waiting = sync.jobs.length;
  const refused = sync.jobs.some((j) => j.refused);
  return (
    <ScrollView style={styles.screen} contentContainerStyle={styles.content}>
      <View style={styles.header}>
        <Text style={text.muted}>{t.today}</Text>
        <Text style={text.title}>{t.hello(session.name)}</Text>
      </View>

      <Tile
        icon="🛍️"
        title={d.toPack}
        detail={toPack.length > 0 ? d.ordersToPack(toPack.length) : d.nothingToPack}
        onPress={() => onOpen("pack")}
        highlight={toPack.length > 0}
      />
      <Tile
        icon="🛵"
        title={d.nextPickup}
        detail={pickup ? d.pickupAt(timeOf(pickup.slotStartsAt), pickup.orders.length) : d.noPickup}
        onPress={() => onOpen("handover")}
        highlight={pickup?.status === "BOOKED"}
      />
      <Tile
        icon="📦"
        title={t.toReceive}
        detail={notes.length > 0 ? t.deliveries(notes.length) : t.noDeliveries}
        onPress={() => onOpen("receive")}
        highlight={notes.length > 0}
      />
      <Tile
        icon="🔢"
        title={t.stockCount}
        detail={count ? t.continueCount(progress, count.linesTotal) : t.startCount}
        onPress={() => onOpen("count")}
        highlight={count !== null}
      />
      <Tile
        icon="🗓️"
        title={d.availability}
        detail={d.availabilityTitle}
        onPress={() => onOpen("availability")}
        highlight={false}
      />
      <Tile
        icon="💰"
        title={e.earnings}
        detail={e.tile}
        onPress={() => onOpen("earnings")}
        highlight={false}
      />

      <Card>
        {waiting === 0 ? (
          <Pill tone="sage" label={t.allSaved} />
        ) : (
          <Pill tone={refused ? "rose" : "butter"} label={t.waitingUpload(waiting)} />
        )}
        {sync.offline ? <Text style={text.body}>{t.offline}</Text> : null}
        {refused ? <Text style={text.body}>{t.needsHelp}</Text> : null}
        {waiting > 0 && !sync.offline ? (
          <BigButton secondary label={t.retryNow} onPress={() => void sync.retry()} />
        ) : null}
      </Card>

      <BigButton secondary label={t.signOut} onPress={onSignOut} />
    </ScrollView>
  );
}

/** Loads deliveries and the open count, falling back to the saved copies when offline. */
export async function refresh(session: StockistSession): Promise<{ notes: Note[]; count: Count | null }> {
  const client = api(session.token);
  const done = await cache.doneNotes();
  const [notesResult, countResult] = await Promise.all([
    client
      .GET("/api/v1/stockists/{stockistId}/inbound-notes", {
        params: { path: { stockistId: session.stockistId } },
      })
      .catch(() => undefined),
    client
      .GET("/api/v1/stockists/{stockistId}/stock-counts/open", {
        params: { path: { stockistId: session.stockistId } },
      })
      .catch(() => undefined),
  ]);
  if (notesResult?.data) await cache.saveNotes(notesResult.data);
  // 204 means "no open count"; only a real response replaces the saved copy.
  if (countResult?.response?.ok) await cache.saveCount(countResult.data ?? null);
  const notes = (await cache.notes()).filter((n) => !done.includes(n.id));
  return { notes, count: await cache.count() };
}

function Tile({
  icon,
  title,
  detail,
  onPress,
  highlight,
}: {
  readonly icon: string;
  readonly title: string;
  readonly detail: string;
  readonly onPress: () => void;
  readonly highlight: boolean;
}) {
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={`${title}: ${detail}`}
      onPress={onPress}
      style={[styles.tile, highlight && styles.tileHighlight]}
    >
      <Text style={styles.icon}>{icon}</Text>
      <View style={styles.tileText}>
        <Text style={text.title}>{title}</Text>
        <Text style={text.body}>{detail}</Text>
      </View>
      <Text style={styles.chevron}>›</Text>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: theme.color.surface },
  content: {
    padding: theme.size.pad,
    paddingTop: 56,
    gap: 16,
    maxWidth: 560,
    width: "100%",
    alignSelf: "center",
  },
  header: { gap: 4, marginBottom: 8 },
  tile: {
    flexDirection: "row",
    alignItems: "center",
    gap: 16,
    minHeight: 88,
    padding: theme.size.pad,
    borderRadius: theme.size.radiusCard,
    borderWidth: 1,
    borderColor: theme.color.outline,
    backgroundColor: theme.color.card,
  },
  tileHighlight: { borderColor: theme.color.primary, backgroundColor: theme.color.primaryTint },
  icon: { fontSize: 32 },
  tileText: { flex: 1, gap: 2 },
  chevron: { fontSize: 32, color: theme.color.textMuted },
});
