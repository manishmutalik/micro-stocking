/**
 * Home screen shell (feature `home`). Build step 1: shows that the app starts with the design
 * system's stockist sizes and can reach the backend. "Today at a glance" arrives in step 3.
 */
import { useEffect, useState } from "react";
import { StyleSheet, Text, View } from "react-native";
import { theme } from "../../theme";

const backendUrl = process.env.EXPO_PUBLIC_BACKEND_URL ?? "http://localhost:8080";

type Status = { readonly data: Record<string, number> } | "unreachable" | "loading";

/** The shell home screen. */
export function HomeScreen() {
  const [status, setStatus] = useState<Status>("loading");

  useEffect(() => {
    fetch(`${backendUrl}/api/v1/system/status`)
      .then((r) => (r.ok ? r.json() : Promise.reject(new Error(String(r.status)))))
      .then((body: { data: Record<string, number> }) => setStatus({ data: body.data }))
      .catch(() => setStatus("unreachable"));
  }, []);

  return (
    <View style={styles.screen}>
      <Text style={styles.title}>Micro Stockist</Text>
      <Text style={styles.body}>Receive stock, pack orders, hand them to the rider.</Text>
      <View style={styles.card}>
        {status === "loading" && <Text style={styles.body}>Connecting…</Text>}
        {status === "unreachable" && (
          <Text style={[styles.pill, styles.pillError]}>Backend not reachable</Text>
        )}
        {typeof status === "object" && (
          <>
            <Text style={[styles.pill, styles.pillOk]}>Backend connected</Text>
            {Object.entries(status.data).map(([table, count]) => (
              <Text key={table} style={styles.body}>
                {table}: {count}
              </Text>
            ))}
          </>
        )}
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: theme.color.surface, padding: theme.size.pad, gap: 16, paddingTop: 64 },
  title: { fontSize: theme.size.title, fontWeight: "700", color: theme.color.text },
  body: { fontSize: theme.size.body, lineHeight: theme.size.bodyLineHeight, color: theme.color.text },
  card: {
    backgroundColor: theme.color.card,
    borderColor: theme.color.outline,
    borderWidth: 1,
    borderRadius: theme.size.radiusCard,
    padding: theme.size.pad,
    gap: 8,
  },
  pill: {
    alignSelf: "flex-start",
    borderRadius: 9999,
    paddingHorizontal: 12,
    paddingVertical: 4,
    fontSize: 14,
  },
  pillOk: { backgroundColor: theme.color.sageTint, color: theme.color.onSage },
  pillError: { backgroundColor: theme.color.roseTint, color: theme.color.onRose },
});
