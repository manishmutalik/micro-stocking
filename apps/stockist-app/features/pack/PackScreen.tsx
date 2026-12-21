/**
 * Pack (design K3): the stockist's orders to pack, earliest deadline first. Opening one shows each item
 * with the batch to take; "Check item" compares the batch on the pack with the hold (wrong item, wrong
 * batch, too close to expiry). A photo of the sealed pack is required, then "Packed" is saved on the
 * phone and uploads in the background (STK-01). "I can't pack this order" hands it to the next
 * stockist and needs internet.
 *
 * Feature: pack. App: Stockist app. Rules: DSP-03, INV-01 (pack photo), STK-01, STK-02, STK-03.
 */
import { useCallback, useEffect, useState } from "react";
import { Pressable, ScrollView, StyleSheet, Text, View } from "react-native";
import { theme } from "../../theme";
import { api } from "../apply/session";
import { BigButton, Card, ErrorText, Field, Pill, text } from "../apply/ui";
import { loadDispatch, timeOf } from "../dispatch/load";
import type { DispatchStrings } from "../dispatch/strings";
import { BackLink } from "../receive/ReceiveScreen";
import type { StockStrings } from "../stock/strings";
import { cache, type PackOrder, type StockistSession } from "../sync/cache";
import { capturePhoto, type SavedPhoto } from "../sync/photos";
import type { Sync } from "../sync/useSync";

/** Props for {@link PackScreen}. */
export interface PackScreenProps {
  readonly session: StockistSession;
  readonly t: StockStrings;
  readonly d: DispatchStrings;
  readonly sync: Sync;
  readonly onBack: () => void;
}

/** The list of orders to pack, or one order being packed. */
export function PackScreen({ session, t, d, sync, onBack }: PackScreenProps) {
  const [orders, setOrders] = useState<{ toPack: PackOrder[]; packed: PackOrder[] }>();
  const [open, setOpen] = useState<PackOrder>();
  const [notice, setNotice] = useState<string>();

  const reload = useCallback(() => {
    void loadDispatch(session).then(setOrders);
  }, [session]);
  useEffect(reload, [reload, sync.jobs.length]);

  if (open) {
    return (
      <PackOrderView
        order={open}
        session={session}
        t={t}
        d={d}
        sync={sync}
        onDone={(message) => {
          setOpen(undefined);
          setNotice(message);
          reload();
        }}
      />
    );
  }
  return (
    <Frame title={d.packTitle} back={t.back} onBack={onBack}>
      {notice ? (
        <Card>
          <Text style={text.body}>✓ {notice}</Text>
        </Card>
      ) : null}
      {orders && orders.toPack.length === 0 ? <Text style={text.body}>{d.nothingToPack}</Text> : null}
      {orders?.toPack.map((o) => (
        <Pressable
          key={o.assignmentId}
          accessibilityRole="button"
          accessibilityLabel={`${o.orderCode} ${o.brandName}`}
          onPress={() => setOpen(o)}
          style={styles.row}
        >
          <View style={styles.rowText}>
            <Text style={text.title}>
              {o.orderCode} · {o.brandName}
            </Text>
            <Text style={text.body}>
              {o.lines.reduce((n, l) => n + l.quantity, 0)} × · {d.packBy(timeOf(o.packDeadline))}
            </Text>
          </View>
          <Text style={styles.chevron}>›</Text>
        </Pressable>
      ))}
      {orders?.packed.map((o) => (
        <View key={o.assignmentId} style={[styles.row, styles.rowDone]}>
          <View style={styles.rowText}>
            <Text style={text.body}>
              {o.orderCode} · {o.brandName}
            </Text>
          </View>
          <Pill tone="sage" label={d.packed} />
        </View>
      ))}
    </Frame>
  );
}

function PackOrderView({
  order,
  session,
  t,
  d,
  sync,
  onDone,
}: {
  readonly order: PackOrder;
  readonly session: StockistSession;
  readonly t: StockStrings;
  readonly d: DispatchStrings;
  readonly sync: Sync;
  readonly onDone: (message?: string) => void;
}) {
  const [photo, setPhoto] = useState<SavedPhoto>();
  const [error, setError] = useState<string>();
  const [confirming, setConfirming] = useState(false);

  async function takePhoto() {
    const taken = await capturePhoto();
    if (taken === "denied") return setError(t.cameraNeeded);
    if (taken) setPhoto(taken);
  }

  async function packed() {
    if (!photo) return setError(d.packPhotoNeeded);
    await sync.save("packed", order.assignmentId, {}, photo);
    await cache.markWorkDone(order.assignmentId);
    onDone(t.savedForUpload);
  }

  async function giveAway() {
    const result = await api(session.token)
      .POST("/api/v1/packs/{assignmentId}/cant-fulfil", {
        params: { path: { assignmentId: order.assignmentId } },
        body: {},
      })
      .catch(() => undefined);
    if (!result?.response.ok) return setError(d.needsInternet);
    await cache.markWorkDone(order.assignmentId);
    onDone(d.givenAway);
  }

  return (
    <Frame title={`${order.orderCode} · ${order.brandName}`} back={t.back} onBack={() => onDone()}>
      <Text style={text.muted}>{d.packBy(timeOf(order.packDeadline))}</Text>
      {order.instructions ? (
        <Card>
          <Text style={text.muted}>{d.instructions}</Text>
          <Text style={text.body}>{order.instructions}</Text>
        </Card>
      ) : null}
      {order.lines.map((line) => (
        <LineCard key={line.skuId} order={order} line={line} session={session} d={d} />
      ))}
      <BigButton
        label={photo ? d.photoTaken : `📷  ${d.takePackPhoto}`}
        secondary={!!photo}
        onPress={() => void takePhoto()}
      />
      <ErrorText text={error} />
      <BigButton label={`✓  ${d.markPacked}`} disabled={!photo} onPress={() => void packed()} />
      {confirming ? (
        <Card>
          <Text style={text.body}>{d.cantFulfilConfirm}</Text>
          <BigButton label={d.yesGiveAway} onPress={() => void giveAway()} />
          <BigButton secondary label={t.back} onPress={() => setConfirming(false)} />
        </Card>
      ) : (
        <BigButton secondary label={d.cantFulfil} onPress={() => setConfirming(true)} />
      )}
    </Frame>
  );
}

/** One item with the batch to take and a batch check (STK-03). */
function LineCard({
  order,
  line,
  session,
  d,
}: {
  readonly order: PackOrder;
  readonly line: PackOrder["lines"][number];
  readonly session: StockistSession;
  readonly d: DispatchStrings;
}) {
  const [batch, setBatch] = useState(line.batches[0]?.batchNumber ?? "");
  const [result, setResult] = useState<{ ok: boolean; message: string }>();

  async function check() {
    const response = await api(session.token)
      .POST("/api/v1/packs/{assignmentId}/scan", {
        params: { path: { assignmentId: order.assignmentId } },
        body: { skuId: line.skuId, batchNumber: batch.trim() },
      })
      .catch(() => undefined);
    const data = response?.data;
    if (!data) return setResult({ ok: false, message: d.needsInternet });
    const message =
      data.problem === "WRONG_BATCH"
        ? d.wrongBatch
        : data.problem === "SHORT_DATED"
          ? d.shortDated
          : data.problem === "NOT_IN_ORDER"
            ? d.notInOrder
            : d.itemOk;
    setResult({ ok: data.ok, message });
  }

  return (
    <Card>
      <Text style={text.title}>
        {line.quantity} × {line.name}
      </Text>
      <Text style={text.muted}>{line.packSize}</Text>
      {line.batches.map((b) => (
        <Text key={b.batchNumber} style={text.body}>
          {d.pickBatch(b.batchNumber, b.expiryDate, b.quantity)}
        </Text>
      ))}
      <View style={styles.checkRow}>
        <View style={styles.checkField}>
          <Field label={d.batchOnPack} value={batch} onChangeText={setBatch} autoCapitalize="characters" />
        </View>
        <View style={styles.checkButton}>
          <BigButton secondary label={d.checkItem} onPress={() => void check()} />
        </View>
      </View>
      {result ? <Text style={[text.body, result.ok ? styles.ok : styles.bad]}>{result.message}</Text> : null}
    </Card>
  );
}

function Frame({
  title,
  back,
  onBack,
  children,
}: {
  readonly title: string;
  readonly back: string;
  readonly onBack: () => void;
  readonly children: React.ReactNode;
}) {
  return (
    <ScrollView
      style={styles.screen}
      contentContainerStyle={styles.content}
      keyboardShouldPersistTaps="handled"
    >
      <BackLink label={back} onPress={onBack} />
      <Text style={text.title}>{title}</Text>
      {children}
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
  row: {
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
  rowDone: { minHeight: 64, backgroundColor: theme.color.surfaceLow },
  rowText: { flex: 1, gap: 2 },
  chevron: { fontSize: 32, color: theme.color.textMuted },
  checkRow: { flexDirection: "row", alignItems: "flex-end", gap: 12 },
  checkField: { flex: 1 },
  checkButton: { width: 150 },
  ok: { color: theme.color.onSage },
  bad: { color: theme.color.onRose },
});
