/**
 * Stock count, one item at a time. The count is blind (INV-08): the screen never shows how many the
 * system expects, only the product, batch and expiry, and asks how many are on the shelf. Progress is
 * saved on the phone after every item (STK-01) and the finished count uploads in the background.
 *
 * Feature: count. App: Stockist app. Rules: INV-08, STK-01, STK-02.
 */
import { useEffect, useState } from "react";
import { Pressable, ScrollView, StyleSheet, Text, TextInput, View } from "react-native";
import { theme } from "../../theme";
import { api } from "../apply/session";
import { BigButton, Card, ErrorText, text } from "../apply/ui";
import { BackLink } from "../receive/ReceiveScreen";
import type { StockStrings } from "../stock/strings";
import { cache, type Count, type StockistSession } from "../sync/cache";
import type { Sync } from "../sync/useSync";

/** Props for {@link CountScreen}. */
export interface CountScreenProps {
  readonly session: StockistSession;
  readonly t: StockStrings;
  readonly sync: Sync;
  readonly onBack: () => void;
}

/** Loads (or starts) the count, then steps through it. */
export function CountScreen({ session, t, sync, onBack }: CountScreenProps) {
  const [count, setCount] = useState<Count | null>();
  const [progress, setProgress] = useState<Record<string, number>>({});
  const [index, setIndex] = useState(0);
  const [error, setError] = useState<string>();
  const [saved, setSaved] = useState(false);

  useEffect(() => {
    void (async () => {
      let current = await cache.count();
      if (!current) {
        const result = await api(session.token)
          .POST("/api/v1/stock-counts", { body: { stockistId: session.stockistId, kind: "MONTHLY" } })
          .catch(() => undefined);
        if (!result?.data) return setError(result ? t.error : t.offline);
        current = result.data;
        await cache.saveCount(current);
      }
      const saved = await cache.countProgress(current.id);
      setProgress(saved);
      setIndex(Math.min(Object.keys(saved).length, Math.max(current.lines.length - 1, 0)));
      setCount(current);
    })();
  }, [session, t]);

  function record(batchId: string, units: number) {
    if (!count) return;
    const next = { ...progress, [batchId]: units };
    setProgress(next);
    void cache.saveCountProgress(count.id, next);
  }

  async function submit() {
    if (!count) return;
    const lines = count.lines.map((l) => ({ batchId: l.batchId, countedUnits: progress[l.batchId] ?? 0 }));
    await sync.save("count", count.id, { lines });
    await cache.saveCountProgress(count.id, {});
    await cache.saveCount(null);
    setSaved(true);
  }

  if (saved) {
    return (
      <Frame t={t} onBack={onBack}>
        <Card>
          <Text style={text.title}>✓ {t.countSaved}</Text>
          <Text style={text.body}>{t.savedForUpload}</Text>
        </Card>
        <BigButton label={t.back} onPress={onBack} />
      </Frame>
    );
  }
  if (!count) {
    return (
      <Frame t={t} onBack={onBack}>
        <ErrorText text={error} />
      </Frame>
    );
  }
  if (count.lines.length === 0) {
    return (
      <Frame t={t} onBack={onBack}>
        <Text style={text.body}>{t.nothingToCount}</Text>
      </Frame>
    );
  }

  const line = count.lines[index];
  const last = index === count.lines.length - 1;
  const counted = Object.keys(progress).length;
  if (!line) return null;
  const units = progress[line.batchId];
  return (
    <Frame t={t} onBack={onBack}>
      <Text style={text.muted}>{t.itemOf(index + 1, count.lines.length)}</Text>
      <Card>
        <Text style={text.title}>{line.skuName}</Text>
        <Text style={text.body}>
          {line.brandName} · {line.packSize}
        </Text>
        <Text style={text.muted}>
          {t.batch} {line.batchNumber} · {t.bestBefore(line.expiryDate)}
        </Text>
      </Card>
      <Text style={text.title}>{t.howMany}</Text>
      <Stepper value={units} label={t.howMany} onChange={(v) => record(line.batchId, v)} />
      <View style={styles.nav}>
        <View style={styles.navButton}>
          <BigButton
            secondary
            label={t.previous}
            disabled={index === 0}
            onPress={() => setIndex(index - 1)}
          />
        </View>
        <View style={styles.navButton}>
          {last ? (
            <BigButton
              label={t.submitCount}
              disabled={counted < count.lines.length}
              onPress={() => void submit()}
            />
          ) : (
            <BigButton label={t.next} disabled={units === undefined} onPress={() => setIndex(index + 1)} />
          )}
        </View>
      </View>
    </Frame>
  );
}

function Frame({
  t,
  onBack,
  children,
}: {
  readonly t: StockStrings;
  readonly onBack: () => void;
  readonly children: React.ReactNode;
}) {
  return (
    <ScrollView
      style={styles.screen}
      contentContainerStyle={styles.content}
      keyboardShouldPersistTaps="handled"
    >
      <BackLink label={t.back} onPress={onBack} />
      <Text style={text.title}>{t.countTitle}</Text>
      {children}
    </ScrollView>
  );
}

/** Big minus / number / plus. The number can also be typed. */
function Stepper({
  value,
  label,
  onChange,
}: {
  readonly value?: number;
  readonly label: string;
  readonly onChange: (v: number) => void;
}) {
  const current = value ?? 0;
  return (
    <View style={styles.stepper}>
      <Pressable
        accessibilityRole="button"
        accessibilityLabel="−1"
        onPress={() => onChange(Math.max(0, current - 1))}
        style={styles.stepButton}
      >
        <Text style={styles.stepText}>−</Text>
      </Pressable>
      <TextInput
        accessibilityLabel={label}
        keyboardType="number-pad"
        style={styles.stepValue}
        value={value === undefined ? "" : String(value)}
        placeholder="0"
        placeholderTextColor={theme.color.textMuted}
        onChangeText={(v) => onChange(Number.parseInt(v.replace(/\D/g, "") || "0", 10))}
      />
      <Pressable
        accessibilityRole="button"
        accessibilityLabel="+1"
        onPress={() => onChange(current + 1)}
        style={styles.stepButton}
      >
        <Text style={styles.stepText}>+</Text>
      </Pressable>
    </View>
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
  nav: { flexDirection: "row", gap: 12 },
  navButton: { flex: 1 },
  stepper: { flexDirection: "row", alignItems: "center", justifyContent: "center", gap: 16 },
  stepButton: {
    width: 72,
    height: 72,
    borderRadius: 36,
    backgroundColor: theme.color.primaryTint,
    alignItems: "center",
    justifyContent: "center",
  },
  stepText: { fontSize: 36, color: theme.color.onPrimary },
  stepValue: {
    width: 120,
    height: 72,
    fontSize: 36,
    textAlign: "center",
    borderWidth: 1,
    borderColor: theme.color.outlineVariant,
    borderRadius: theme.size.radiusButton,
    backgroundColor: theme.color.card,
    color: theme.color.text,
  },
});
