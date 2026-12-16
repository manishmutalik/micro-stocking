/**
 * Apply, step 2: the application form. The phone's location decides the delivery area; the backend
 * refuses addresses outside every open area with a plain message.
 *
 * Feature: apply. App: Stockist app. Rules: IDN-02 (the application then needs five checks).
 */
import * as Location from "expo-location";
import { useState } from "react";
import { Text } from "react-native";
import { api, messageOf } from "./session";
import type { Language, Strings } from "./strings";
import { BigButton, ErrorText, Field, text } from "./ui";

/** Props for {@link FormStep}. */
export interface FormStepProps {
  readonly t: Strings;
  readonly token: string;
  readonly language: Language;
  /** Called once the application exists. */
  readonly onApplied: () => void;
}

/** Name, address, storage point and location. */
export function FormStep({ t, token, language, onApplied }: FormStepProps) {
  const [name, setName] = useState("");
  const [address, setAddress] = useState("");
  const [storage, setStorage] = useState("");
  const [location, setLocation] = useState<{ latitude: number; longitude: number }>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string>();

  async function locate() {
    setError(undefined);
    const permission = await Location.requestForegroundPermissionsAsync();
    if (permission.status !== "granted") return setError(t.locationNeeded);
    const position = await Location.getCurrentPositionAsync({}).catch(() => undefined);
    if (!position) return setError(t.locationNeeded);
    setLocation({ latitude: position.coords.latitude, longitude: position.coords.longitude });
  }

  async function submit() {
    if (!location) return;
    setBusy(true);
    setError(undefined);
    const client = api(token);
    const cities = await client.GET("/api/v1/cities").catch(() => undefined);
    // The pilot runs in one city; the backend still checks that the point is inside an open area.
    const cityId = cities?.data?.[0]?.id;
    if (!cityId) {
      setBusy(false);
      return setError(t.error);
    }
    const { data, error: failure } = await client
      .POST("/api/v1/stockists/applications", {
        body: {
          displayName: name.trim(),
          address: address.trim(),
          storagePoint: storage.trim() || null,
          cityId,
          latitude: location.latitude,
          longitude: location.longitude,
          preferredLanguage: language,
        },
      })
      .catch(() => ({ data: undefined, error: undefined }));
    setBusy(false);
    if (!data) return setError(messageOf(failure, t.error));
    onApplied();
  }

  return (
    <>
      <Field label={t.nameLabel} value={name} onChangeText={setName} autoComplete="name" />
      <Field label={t.addressLabel} value={address} onChangeText={setAddress} multiline />
      <Field label={t.storageLabel} hint={t.storageHint} value={storage} onChangeText={setStorage} />
      {location ? (
        <Text style={text.body}>✓ {t.locationSaved}</Text>
      ) : (
        <BigButton secondary label={t.useLocation} onPress={locate} />
      )}
      <ErrorText text={error} />
      <BigButton
        label={t.apply}
        onPress={submit}
        disabled={busy || !location || name.trim().length < 2 || address.trim().length < 5}
      />
    </>
  );
}
