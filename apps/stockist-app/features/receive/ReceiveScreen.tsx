/**
 * Receive stock (design K2): open a delivery, scan each carton's QR, confirm batch and expiry, flag
 * damage, take a photo of the stock on the shelf, finish. Everything is saved on the phone as it
 * happens and uploaded in the background (STK-01). A carton expiring too soon is shown as "Don't
 * accept" straight away (INV-02); the server checks it again.
 *
 * Feature: receive. App: Stockist app. Rules: INV-01 (shelf photo), INV-02, STK-01, STK-02.
 */
import * as ImagePicker from "expo-image-picker";
import { useEffect, useState } from "react";
import { Platform, Pressable, ScrollView, StyleSheet, Text, View } from "react-native";
import { theme } from "../../theme";
import { refresh } from "../home/HomeScreen";
import { BigButton, Card, ErrorText, Field, text } from "../apply/ui";
import type { StockStrings } from "../stock/strings";
import { cache, type CartonEntry, type Note, type StockistSession } from "../sync/cache";
import { keepPhoto, type SavedPhoto } from "../sync/photos";
import type { Sync } from "../sync/useSync";
import { CartonScanner } from "./CartonScanner";

/** Props for {@link ReceiveScreen}. */
export interface ReceiveScreenProps {
  readonly session: StockistSession;
  readonly t: StockStrings;
  readonly sync: Sync;
  readonly onBack: () => void;
}

/** The list of deliveries, then one delivery. */
export function ReceiveScreen({ session, t, sync, onBack }: ReceiveScreenProps) {
  const [notes, setNotes] = useState<Note[]>([]);
  const [open, setOpen] = useState<Note>();

  useEffect(() => {
    void refresh(session).then((r) => setNotes(r.notes));
  }, [session]);

  if (open) {
    return (
      <DeliveryScreen
        note={open}
        t={t}
        sync={sync}
        onDone={() => {
          setNotes(notes.filter((n) => n.id !== open.id));
          setOpen(undefined);
        }}
        onBack={() => setOpen(undefined)}
      />
    );
  }
  return (
    <ScrollView style={styles.screen} contentContainerStyle={styles.content}>
      <BackLink label={t.back} onPress={onBack} />
      <Text style={text.title}>{t.receiveStock}</Text>
      {notes.length === 0 ? <Text style={text.body}>{t.noDeliveries}</Text> : null}
      {notes.map((note) => (
        <Pressable key={note.id} accessibilityRole="button" onPress={() => setOpen(note)} style={styles.row}>
          <Text style={styles.rowIcon}>📦</Text>
          <View style={styles.rowText}>
            <Text style={text.title}>{t.from(note.brandName)}</Text>
            <Text style={text.body}>
              {t.cartonsDone(0, note.cartons.length)} · {t.units(note.totalUnits)}
            </Text>
          </View>
        </Pressable>
      ))}
    </ScrollView>
  );
}

function DeliveryScreen({
  note,
  t,
  sync,
  onDone,
  onBack,
}: {
  readonly note: Note;
  readonly t: StockStrings;
  readonly sync: Sync;
  readonly onDone: () => void;
  readonly onBack: () => void;
}) {
  const [scanned, setScanned] = useState<Record<string, CartonEntry>>({});
  const [editing, setEditing] = useState<string>();
  const [photo, setPhoto] = useState<SavedPhoto>();
  const [message, setMessage] = useState<string>();

  useEffect(() => {
    void cache.receiveProgress(note.id).then(setScanned);
  }, [note.id]);

  function update(next: Record<string, CartonEntry>) {
    setScanned(next);
    void cache.saveReceiveProgress(note.id, next); // STK-01: saved on the phone at every scan
  }

  function scan(code: string) {
    const label = code.trim().toUpperCase();
    const carton = note.cartons.find((c) => c.labelCode === label);
    if (!carton) return setMessage(t.notOnDelivery);
    if (scanned[label]) return setMessage(`${label}: ${t.alreadyScanned}`);
    setMessage(undefined);
    update({
      ...scanned,
      [label]: { labelCode: label, receivedUnits: carton.expectedUnits, damagedUnits: 0 },
    });
  }

  async function takePhoto() {
    const result =
      Platform.OS === "web"
        ? await ImagePicker.launchImageLibraryAsync({ mediaTypes: ["images"], quality: 0.6 })
        : await ImagePicker.requestCameraPermissionsAsync().then((p) =>
            p.granted ? ImagePicker.launchCameraAsync({ mediaTypes: ["images"], quality: 0.6 }) : undefined,
          );
    const asset = result && !result.canceled ? result.assets[0] : undefined;
    if (!result) return setMessage(t.cameraNeeded);
    if (asset) setPhoto(await keepPhoto(asset));
  }

  async function finish() {
    if (!photo) return setMessage(t.photoNeeded);
    await sync.save("receive", note.id, { cartons: Object.values(scanned) }, photo);
    await cache.markNoteDone(note.id);
    await cache.saveReceiveProgress(note.id, {});
    onDone();
  }

  const done = Object.keys(scanned).length;
  const missing = note.cartons.length - done;
  return (
    <ScrollView
      style={styles.screen}
      contentContainerStyle={styles.content}
      keyboardShouldPersistTaps="handled"
    >
      <BackLink label={t.back} onPress={onBack} />
      <View style={styles.titleRow}>
        <View>
          <Text style={text.title}>{t.receiveStock}</Text>
          <Text style={text.muted}>{t.from(note.brandName)}</Text>
        </View>
        <Text style={styles.counter}>{t.cartonsDone(done, note.cartons.length)}</Text>
      </View>

      <CartonScanner hint={t.pointAtQr} cameraNeeded={t.cameraNeeded} onScan={scan} />
      <ManualCode t={t} onAdd={scan} />
      <ErrorText text={message} />

      {note.cartons
        .filter((c) => scanned[c.labelCode])
        .map((carton) => {
          const entry = scanned[carton.labelCode] as CartonEntry;
          const expiry = entry.expiryDate ?? carton.expiryDate;
          // INV-02: refuse at the door if the expiry is before the earliest date accepted today.
          const tooSoon = expiry < note.minExpiryToReceive;
          return (
            <Card key={carton.id}>
              <Pressable
                accessibilityRole="button"
                onPress={() => setEditing(editing === carton.labelCode ? undefined : carton.labelCode)}
                style={styles.cartonRow}
              >
                <View style={styles.rowText}>
                  <Text style={styles.cartonTitle}>
                    {carton.skuName} ·{" "}
                    {tooSoon ? t.expiryTooSoon : t.units(entry.receivedUnits - entry.damagedUnits)}
                  </Text>
                  <Text style={text.muted}>{tooSoon ? t.dontAccept : t.bestBefore(expiry)}</Text>
                </View>
                <Text style={[styles.status, tooSoon ? styles.refused : styles.ok]}>
                  {tooSoon ? "⛔" : "✓"}
                </Text>
              </Pressable>
              {editing === carton.labelCode ? (
                <CartonEditor
                  t={t}
                  entry={entry}
                  batch={carton.batchNumber}
                  expiry={carton.expiryDate}
                  onChange={(e) => update({ ...scanned, [carton.labelCode]: e })}
                />
              ) : null}
            </Card>
          );
        })}

      <BigButton
        label={photo ? t.retakePhoto : `📷  ${t.takeShelfPhoto}`}
        onPress={() => void takePhoto()}
        secondary={!!photo}
      />
      <BigButton
        secondary
        label={t.reportDamage}
        disabled={done === 0}
        onPress={() => setEditing(Object.keys(scanned).at(-1))}
      />
      {missing > 0 && done > 0 ? <Text style={text.muted}>{t.missingCartons(missing)}</Text> : null}
      <BigButton label={t.finish} disabled={done === 0 && !photo} onPress={() => void finish()} />
    </ScrollView>
  );
}

function CartonEditor({
  t,
  entry,
  batch,
  expiry,
  onChange,
}: {
  readonly t: StockStrings;
  readonly entry: CartonEntry;
  readonly batch: string;
  readonly expiry: string;
  readonly onChange: (entry: CartonEntry) => void;
}) {
  const number = (value: string) => Math.max(0, Number.parseInt(value.replace(/\D/g, "") || "0", 10));
  return (
    <View style={styles.editor}>
      <Field
        label={t.unitsReceived}
        keyboardType="number-pad"
        value={String(entry.receivedUnits)}
        onChangeText={(v) => onChange({ ...entry, receivedUnits: number(v) })}
      />
      <Field
        label={t.damaged}
        keyboardType="number-pad"
        value={String(entry.damagedUnits)}
        onChangeText={(v) => onChange({ ...entry, damagedUnits: Math.min(number(v), entry.receivedUnits) })}
      />
      <Field
        label={t.batch}
        value={entry.batchNumber ?? batch}
        onChangeText={(v) => onChange({ ...entry, batchNumber: v === batch ? undefined : v })}
      />
      <Field
        label={t.expiry}
        value={entry.expiryDate ?? expiry}
        onChangeText={(v) =>
          onChange({ ...entry, expiryDate: v === expiry || !/^\d{4}-\d{2}-\d{2}$/.test(v) ? undefined : v })
        }
      />
    </View>
  );
}

function ManualCode({ t, onAdd }: { readonly t: StockStrings; readonly onAdd: (code: string) => void }) {
  const [code, setCode] = useState("");
  return (
    <View style={styles.manual}>
      <View style={styles.rowText}>
        <Field
          label={t.typeCode}
          autoCapitalize="characters"
          value={code}
          onChangeText={setCode}
          placeholder="MS-…"
        />
      </View>
      <BigButton
        secondary
        label={t.add}
        disabled={code.trim().length < 4}
        onPress={() => {
          onAdd(code);
          setCode("");
        }}
      />
    </View>
  );
}

/** A large "‹ Back" link. */
export function BackLink({ label, onPress }: { readonly label: string; readonly onPress: () => void }) {
  return (
    <Pressable accessibilityRole="button" onPress={onPress} style={styles.back}>
      <Text style={text.body}>‹ {label}</Text>
    </Pressable>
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
  back: { minHeight: 44, justifyContent: "center", alignSelf: "flex-start" },
  titleRow: { flexDirection: "row", justifyContent: "space-between", alignItems: "flex-start", gap: 12 },
  counter: {
    fontSize: 16,
    color: theme.color.onPrimary,
    backgroundColor: theme.color.primaryTint,
    borderRadius: 9999,
    paddingHorizontal: 12,
    paddingVertical: 4,
    overflow: "hidden",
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
  rowIcon: { fontSize: 32 },
  rowText: { flex: 1, gap: 2 },
  cartonRow: { flexDirection: "row", alignItems: "center", gap: 12, minHeight: theme.size.touchTarget },
  cartonTitle: { fontSize: theme.size.body, fontWeight: "600", color: theme.color.text },
  status: { fontSize: 28, width: 40, textAlign: "center" },
  ok: { color: theme.color.onSage },
  refused: { color: theme.color.onRose },
  editor: { gap: 12 },
  manual: { flexDirection: "row", alignItems: "flex-end", gap: 12 },
});
