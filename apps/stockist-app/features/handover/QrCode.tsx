/**
 * A QR code drawn with plain views, so it works the same on the phone and on web without an SVG or
 * canvas library. The `qrcode` package only works out the modules; each dark module is a square.
 *
 * Feature: handover. App: Stockist app. Rules: STK-02 (the rider scans; nothing to read out).
 */
import QRCode from "qrcode";
import { useMemo } from "react";
import { StyleSheet, View } from "react-native";

/** Props for {@link QrCode}. */
export interface QrCodeProps {
  readonly value: string;
  /** Width and height in points, quiet zone included. */
  readonly size: number;
}

/** The QR code for `value`. */
export function QrCode({ value, size }: QrCodeProps) {
  const rows = useMemo(() => {
    const { modules } = QRCode.create(value, { errorCorrectionLevel: "M" });
    return Array.from({ length: modules.size }, (_, r) =>
      Array.from({ length: modules.size }, (_, c) => modules.get(r, c) === 1),
    );
  }, [value]);
  const quiet = 4;
  const cell = Math.floor(size / (rows.length + quiet * 2));
  return (
    <View
      accessibilityRole="image"
      accessibilityLabel={value}
      style={[styles.box, { padding: cell * quiet, width: cell * (rows.length + quiet * 2) }]}
    >
      {rows.map((row, r) => (
        <View key={r} style={styles.row}>
          {row.map((dark, c) => (
            <View key={c} style={{ width: cell, height: cell, backgroundColor: dark ? "#000" : "#fff" }} />
          ))}
        </View>
      ))}
    </View>
  );
}

const styles = StyleSheet.create({
  box: { backgroundColor: "#fff", alignSelf: "center", borderRadius: 8 },
  row: { flexDirection: "row" },
});
