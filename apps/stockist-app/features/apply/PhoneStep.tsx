/**
 * Apply, step 1: phone OTP sign-in (handover `apply`: "Phone OTP"). The backend limits tries and
 * requests (IDN-01).
 *
 * Feature: apply. App: Stockist app. Rules: IDN-01.
 */
import { useState } from "react";
import { Text } from "react-native";
import { api, messageOf } from "./session";
import type { Strings } from "./strings";
import { BigButton, ErrorText, Field, text } from "./ui";

/** Props for {@link PhoneStep}. */
export interface PhoneStepProps {
  readonly t: Strings;
  /** Called with the new token after the code is accepted. */
  readonly onSignedIn: (token: string, stockistId: string | undefined) => void;
}

/** Mobile number, then the code. */
export function PhoneStep({ t, onSignedIn }: PhoneStepProps) {
  const [phone, setPhone] = useState("");
  const [code, setCode] = useState("");
  const [challenge, setChallenge] = useState<{ id: string; devCode?: string }>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string>();

  async function sendCode() {
    setBusy(true);
    setError(undefined);
    const { data, error: failure } = await api()
      .POST("/api/v1/auth/otp/request", { body: { phone, purpose: "STOCKIST" } })
      .catch(() => ({ data: undefined, error: undefined }));
    setBusy(false);
    if (!data) return setError(messageOf(failure, t.error));
    setChallenge({ id: data.challengeId, devCode: data.devCode ?? undefined });
  }

  async function verify() {
    if (!challenge) return;
    setBusy(true);
    setError(undefined);
    const { data, error: failure } = await api()
      .POST("/api/v1/auth/otp/verify", { body: { challengeId: challenge.id, code } })
      .catch(() => ({ data: undefined, error: undefined }));
    setBusy(false);
    if (!data) return setError(messageOf(failure, t.error));
    onSignedIn(data.token, data.stockistId ?? undefined);
  }

  if (!challenge) {
    return (
      <>
        <Field
          label={t.phoneLabel}
          value={phone}
          onChangeText={setPhone}
          keyboardType="phone-pad"
          autoComplete="tel"
        />
        <ErrorText text={error} />
        <BigButton label={t.sendCode} onPress={sendCode} disabled={busy || phone.trim().length < 10} />
      </>
    );
  }
  return (
    <>
      <Text style={text.muted}>
        {t.codeSent} {phone}
      </Text>
      {challenge.devCode ? (
        <Text style={text.muted}>
          {t.devCode} {challenge.devCode}
        </Text>
      ) : null}
      <Field
        label={t.codeLabel}
        value={code}
        onChangeText={setCode}
        keyboardType="number-pad"
        maxLength={6}
        autoComplete="one-time-code"
      />
      <ErrorText text={error} />
      <BigButton label={t.continue} onPress={verify} disabled={busy || code.length < 4} />
    </>
  );
}
