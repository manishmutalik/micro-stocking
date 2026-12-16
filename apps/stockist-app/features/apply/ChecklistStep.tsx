/**
 * Apply, step 3 (design K7): "Become a stockist" checklist. Five rows, each with an icon, title and
 * status pill, and a progress bar "n of 5 done". Tapping a row opens the camera to photograph the
 * document. The FSSAI row offers "We'll help" because ops can register on the applicant's behalf.
 *
 * Feature: apply. App: Stockist app. Rules: IDN-02 (five checks), IDN-04 (documents encrypted).
 */
import type { components } from "@microstock/api-client";
import * as ImagePicker from "expo-image-picker";
import { useState } from "react";
import { Platform, Pressable, StyleSheet, Text, View } from "react-native";
import { theme } from "../../theme";
import { uploadDocument } from "./session";
import type { Strings } from "./strings";
import { BigButton, Card, ErrorText, Pill, text, type PillTone } from "./ui";

type Application = components["schemas"]["StockistApplicationView"];
type Check = Application["checks"][number];

const icons: Record<Check["check"], string> = {
  ID_PROOF: "🪪",
  ADDRESS_PROOF: "🏠",
  POLICE_VERIFICATION: "👮",
  SOCIETY_NOC: "🏢",
  FSSAI_REGISTRATION: "📄",
};

function pill(check: Check, t: Strings): { tone: PillTone; label: string } {
  switch (check.status) {
    case "APPROVED":
      return { tone: "sage", label: t.done };
    case "PENDING":
      return { tone: "butter", label: t.inReview };
    case "REJECTED":
      return { tone: "rose", label: t.uploadAgain };
    default:
      return { tone: "primary", label: check.check === "FSSAI_REGISTRATION" ? t.weHelp : t.upload };
  }
}

/** Props for {@link ChecklistStep}. */
export interface ChecklistStepProps {
  readonly t: Strings;
  readonly token: string;
  readonly application: Application;
  /** Reloads the application after an upload or on "Refresh". */
  readonly onChanged: () => void;
}

/** The five-document checklist. */
export function ChecklistStep({ t, token, application, onChanged }: ChecklistStepProps) {
  const [uploading, setUploading] = useState<string>();
  const [error, setError] = useState<string>();
  const done = application.approvedChecks;
  const total = application.totalChecks;

  async function photograph(check: Check) {
    setError(undefined);
    let result: ImagePicker.ImagePickerResult;
    if (Platform.OS === "web") {
      result = await ImagePicker.launchImageLibraryAsync({ mediaTypes: ["images"], quality: 0.7 });
    } else {
      const permission = await ImagePicker.requestCameraPermissionsAsync();
      if (!permission.granted) return setError(t.cameraNeeded);
      result = await ImagePicker.launchCameraAsync({ mediaTypes: ["images"], quality: 0.7 });
    }
    const photo = result.canceled ? undefined : result.assets[0];
    if (!photo) return;
    setUploading(check.check);
    const failure = await uploadDocument(token, application.id, check.check, photo, t.error);
    setUploading(undefined);
    if (failure) setError(failure);
    onChanged();
  }

  return (
    <>
      <View style={styles.progressRow}>
        <Text style={text.body}>{t.progress(done, total)}</Text>
        <View
          style={styles.track}
          accessibilityRole="progressbar"
          accessibilityValue={{ min: 0, max: total, now: done }}
        >
          <View style={[styles.fill, { width: `${(done / total) * 100}%` }]} />
        </View>
      </View>
      <Text style={text.muted}>{t.tapToPhotograph}</Text>
      <Card>
        {application.checks.map((check) => {
          const status = pill(check, t);
          const editable = check.status === "MISSING" || check.status === "REJECTED";
          return (
            <Pressable
              key={check.check}
              accessibilityRole="button"
              accessibilityLabel={`${t.checks[check.check]}: ${status.label}`}
              disabled={!editable || uploading !== undefined}
              onPress={() => photograph(check)}
              style={styles.row}
            >
              <Text style={styles.icon} accessibilityElementsHidden>
                {icons[check.check]}
              </Text>
              <View style={styles.rowText}>
                <Text style={text.body}>{t.checks[check.check]}</Text>
                {check.status === "REJECTED" && check.reviewNote ? (
                  <Text style={styles.reason}>{check.reviewNote}</Text>
                ) : null}
              </View>
              <Pill tone={status.tone} label={uploading === check.check ? t.uploading : status.label} />
            </Pressable>
          );
        })}
      </Card>
      <ErrorText text={error} />
      <BigButton secondary label={t.refresh} onPress={onChanged} />
    </>
  );
}

const styles = StyleSheet.create({
  progressRow: { gap: 8 },
  track: { height: 10, borderRadius: 9999, backgroundColor: theme.color.surfaceLow, overflow: "hidden" },
  fill: { height: 10, borderRadius: 9999, backgroundColor: theme.color.onSage },
  row: { minHeight: theme.size.touchTarget, flexDirection: "row", alignItems: "center", gap: 12 },
  icon: { fontSize: 24, width: 32, textAlign: "center" },
  rowText: { flex: 1, gap: 2 },
  reason: { fontSize: 14, color: theme.color.onRose },
});
