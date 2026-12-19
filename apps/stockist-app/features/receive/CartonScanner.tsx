/**
 * The camera view that reads carton QR labels. Uses expo-camera's built-in code scanner, which also
 * works in the browser for local development (ADR 0015). The same code is not reported twice in a row.
 *
 * Feature: receive. App: Stockist app. Rules: STK-02 (point the phone, no typing).
 */
import { CameraView, useCameraPermissions } from "expo-camera";
import { useRef } from "react";
import { StyleSheet, Text, View } from "react-native";
import { theme } from "../../theme";
import { BigButton, text } from "../apply/ui";

/** Props for {@link CartonScanner}. */
export interface CartonScannerProps {
  readonly hint: string;
  readonly cameraNeeded: string;
  readonly onScan: (code: string) => void;
}

/** The scanner window. */
export function CartonScanner({ hint, cameraNeeded, onScan }: CartonScannerProps) {
  const [permission, requestPermission] = useCameraPermissions();
  const last = useRef<{ code: string; at: number }>({ code: "", at: 0 });

  if (!permission?.granted) {
    return (
      <View style={[styles.window, styles.placeholder]}>
        <Text style={styles.icon}>📷</Text>
        <Text style={text.body}>{hint}</Text>
        <BigButton label={cameraNeeded} onPress={() => void requestPermission()} />
      </View>
    );
  }
  return (
    <View style={styles.window}>
      <CameraView
        style={StyleSheet.absoluteFill}
        facing="back"
        barcodeScannerSettings={{ barcodeTypes: ["qr"] }}
        onBarcodeScanned={({ data }) => {
          const now = Date.now();
          // The camera reports the same code many times a second; take it once per 3 seconds.
          if (data === last.current.code && now - last.current.at < 3_000) return;
          last.current = { code: data, at: now };
          onScan(data);
        }}
      />
      <Text style={styles.overlay}>{hint}</Text>
    </View>
  );
}

const styles = StyleSheet.create({
  window: {
    height: 240,
    borderRadius: theme.size.radiusCard,
    overflow: "hidden",
    backgroundColor: theme.color.surfaceLow,
    justifyContent: "flex-end",
  },
  placeholder: { alignItems: "center", justifyContent: "center", gap: 12, padding: theme.size.pad },
  icon: { fontSize: 40 },
  overlay: {
    margin: 12,
    alignSelf: "center",
    fontSize: 16,
    color: theme.color.text,
    backgroundColor: theme.color.card,
    borderRadius: 9999,
    paddingHorizontal: 14,
    paddingVertical: 6,
    overflow: "hidden",
  },
});
