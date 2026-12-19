/**
 * The `apply` feature: phone OTP → application form → document checklist (K7) → status. On start
 * it resumes from the saved token, so an applicant can close the app and come back later.
 *
 * Feature: apply. App: Stockist app. Rules: IDN-01, IDN-02, STK-02.
 */
import type { components } from "@microstock/api-client";
import { useCallback, useEffect, useState } from "react";
import { ScrollView, StyleSheet, Text, View } from "react-native";
import { theme } from "../../theme";
import { ChecklistStep } from "./ChecklistStep";
import { FormStep } from "./FormStep";
import { PhoneStep } from "./PhoneStep";
import { api, clearToken, loadToken, saveToken } from "./session";
import { strings, type Language } from "./strings";
import { BigButton, Card, LanguageSwitch, text } from "./ui";

type Application = components["schemas"]["StockistApplicationView"];

type Stage =
  | { kind: "loading" }
  | { kind: "phone" }
  | { kind: "form"; token: string }
  | { kind: "checklist"; token: string; application: Application };

/** Who has been approved, handed to the rest of the app. */
export interface ApprovedStockist {
  readonly token: string;
  readonly stockistId: string;
  readonly name: string;
  readonly language: Language;
}

/** Props for {@link ApplyFlow}. */
export interface ApplyFlowProps {
  /** Called when the stockist is approved and taps continue. */
  readonly onApproved: (stockist: ApprovedStockist) => void;
}

/** The whole apply flow. */
export function ApplyFlow({ onApproved }: ApplyFlowProps) {
  const [language, setLanguage] = useState<Language>("en");
  const [stage, setStage] = useState<Stage>({ kind: "loading" });
  const t = strings[language];

  // Loads where the applicant is: no token → phone; token without profile → form; else checklist.
  const resume = useCallback(async (token: string | undefined) => {
    if (!token) return setStage({ kind: "phone" });
    const me = await api(token)
      .GET("/api/v1/me")
      .catch(() => undefined);
    if (!me?.data) {
      await clearToken();
      return setStage({ kind: "phone" });
    }
    const stockistId = me.data.stockistId;
    if (!stockistId) return setStage({ kind: "form", token });
    const { data } = await api(token).GET("/api/v1/stockists/{id}", { params: { path: { id: stockistId } } });
    if (!data) return setStage({ kind: "form", token });
    if (["en", "hi", "mr"].includes(data.preferredLanguage)) setLanguage(data.preferredLanguage as Language);
    setStage({ kind: "checklist", token, application: data });
  }, []);

  useEffect(() => {
    void loadToken().then(resume);
  }, [resume]);

  async function signedIn(token: string) {
    await saveToken(token);
    await resume(token);
  }

  // After applying, the token is renewed so it carries the new stockist profile (ADR 0013).
  async function applied(token: string) {
    const { data } = await api(token).POST("/api/v1/auth/refresh");
    const fresh = data?.token ?? token;
    await saveToken(fresh);
    await resume(fresh);
  }

  async function signOut() {
    await clearToken();
    setStage({ kind: "phone" });
  }

  const application = stage.kind === "checklist" ? stage.application : undefined;
  return (
    <ScrollView
      style={styles.screen}
      contentContainerStyle={styles.content}
      keyboardShouldPersistTaps="handled"
    >
      <LanguageSwitch value={language} onChange={setLanguage} />
      <View style={styles.header}>
        <Text style={text.title}>{t.title}</Text>
        <Text style={text.muted}>{t.tagline}</Text>
      </View>
      {stage.kind === "phone" ? <PhoneStep t={t} onSignedIn={signedIn} /> : null}
      {stage.kind === "form" ? (
        <FormStep t={t} token={stage.token} language={language} onApplied={() => applied(stage.token)} />
      ) : null}
      {stage.kind === "checklist" && application?.status === "APPLIED" ? (
        <ChecklistStep
          t={t}
          token={stage.token}
          application={application}
          onChanged={() => resume(stage.token)}
        />
      ) : null}
      {application && application.status !== "APPLIED" ? (
        <Card>
          <Text style={text.title}>
            {application.status === "APPROVED"
              ? t.approvedTitle
              : application.status === "REJECTED"
                ? t.rejectedTitle
                : t.suspendedTitle}
          </Text>
          <Text style={text.body}>
            {application.status === "APPROVED" ? t.approvedBody : (application.statusReason ?? "")}
          </Text>
          {application.status === "APPROVED" && stage.kind === "checklist" ? (
            <BigButton
              label={t.continue}
              onPress={() =>
                onApproved({
                  token: stage.token,
                  stockistId: application.id,
                  name: application.displayName,
                  language,
                })
              }
            />
          ) : null}
        </Card>
      ) : null}
      {stage.kind === "form" || stage.kind === "checklist" ? (
        <BigButton secondary label={t.signOut} onPress={signOut} />
      ) : null}
    </ScrollView>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: theme.color.surface },
  content: {
    padding: theme.size.pad,
    paddingTop: 56,
    gap: 20,
    maxWidth: 560,
    width: "100%",
    alignSelf: "center",
  },
  header: { gap: 4 },
});
