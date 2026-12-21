/**
 * Handover (design K4): today's and tomorrow's pickups. Each shows a QR code for the rider, the orders
 * on the trip and whether each is packed. Once the rider is booked, the stockist takes a photo of the
 * packs handed over and taps "Handed over"; this is saved on the phone and uploads in the background
 * (STK-01), and the order shows "picked up".
 *
 * Feature: handover. App: Stockist app. Rules: DSP-04, INV-01 (handover photo), STK-01, STK-02.
 */
import { useCallback, useEffect, useState } from "react";
import { ScrollView, StyleSheet, Text, View } from "react-native";
import { theme } from "../../theme";
import { BigButton, Card, ErrorText, Pill, text } from "../apply/ui";
import { carrierName, loadDispatch, timeOf } from "../dispatch/load";
import type { DispatchStrings } from "../dispatch/strings";
import { BackLink } from "../receive/ReceiveScreen";
import type { StockStrings } from "../stock/strings";
import { cache, type Pickup, type StockistSession } from "../sync/cache";
import { capturePhoto, type SavedPhoto } from "../sync/photos";
import type { Sync } from "../sync/useSync";
import { QrCode } from "./QrCode";

/** Props for {@link HandoverScreen}. */
export interface HandoverScreenProps {
  readonly session: StockistSession;
  readonly t: StockStrings;
  readonly d: DispatchStrings;
  readonly sync: Sync;
  readonly onBack: () => void;
}

/** The pickups, each with its QR code and handover button. */
export function HandoverScreen({ session, t, d, sync, onBack }: HandoverScreenProps) {
  const [pickups, setPickups] = useState<Pickup[]>();
  const [done, setDone] = useState<string[]>([]);

  const reload = useCallback(() => {
    void loadDispatch(session).then((r) => setPickups(r.pickups));
    void cache.doneWork().then(setDone);
  }, [session]);
  useEffect(reload, [reload, sync.jobs.length]);

  return (
    <ScrollView style={styles.screen} contentContainerStyle={styles.content}>
      <BackLink label={t.back} onPress={onBack} />
      <Text style={text.title}>{d.handoverTitle}</Text>
      {pickups && pickups.length === 0 ? <Text style={text.body}>{d.noPickups}</Text> : null}
      {pickups?.map((p) => (
        <PickupCard
          key={p.tripId}
          pickup={p}
          handedOver={p.status === "PICKED_UP" || done.includes(p.tripId)}
          t={t}
          d={d}
          sync={sync}
          onSaved={reload}
        />
      ))}
    </ScrollView>
  );
}

function PickupCard({
  pickup,
  handedOver,
  t,
  d,
  sync,
  onSaved,
}: {
  readonly pickup: Pickup;
  readonly handedOver: boolean;
  readonly t: StockStrings;
  readonly d: DispatchStrings;
  readonly sync: Sync;
  readonly onSaved: () => void;
}) {
  const [photo, setPhoto] = useState<SavedPhoto>();
  const [error, setError] = useState<string>();
  const booked = pickup.status === "BOOKED";

  async function takePhoto() {
    const taken = await capturePhoto();
    if (taken === "denied") return setError(t.cameraNeeded);
    if (taken) setPhoto(taken);
  }

  async function handOver() {
    if (!photo) return;
    await sync.save("handover", pickup.tripId, {}, photo);
    await cache.markWorkDone(pickup.tripId);
    onSaved();
  }

  return (
    <Card>
      <View style={styles.head}>
        <Text style={text.title}>{timeOf(pickup.slotStartsAt)}</Text>
        <Pill
          tone={handedOver ? "sage" : booked ? "primary" : "butter"}
          label={handedOver ? d.handedOver : booked ? pickup.tripCode : d.notBooked}
        />
      </View>
      {pickup.carrierCode ? <Text style={text.muted}>{d.rider(carrierName(pickup.carrierCode))}</Text> : null}
      {booked && !handedOver ? (
        <>
          <Text style={text.body}>{d.showQr}</Text>
          <QrCode value={pickup.qrText} size={220} />
        </>
      ) : null}
      {pickup.orders.map((o) => (
        <Text key={o.orderCode} style={text.body}>
          {o.ready ? "✓" : "○"} {o.orderCode} · {o.brandName}
          {o.ready ? "" : ` (${d.notReady})`}
        </Text>
      ))}
      {handedOver ? (
        <Text style={text.body}>✓ {d.handoverDone}</Text>
      ) : booked ? (
        <>
          <BigButton
            label={photo ? d.photoTaken : `📷  ${d.takeHandoverPhoto}`}
            secondary={!!photo}
            onPress={() => void takePhoto()}
          />
          <ErrorText text={error} />
          <BigButton label={`✓  ${d.handedOver}`} disabled={!photo} onPress={() => void handOver()} />
        </>
      ) : null}
    </Card>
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
  head: { flexDirection: "row", justifyContent: "space-between", alignItems: "center", gap: 12 },
});
