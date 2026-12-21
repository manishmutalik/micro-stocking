/**
 * Keeps photos safe until they are uploaded: on the phone they are copied out of the camera cache into
 * the app's documents folder (which the system doesn't clear); on web they become data URLs.
 *
 * Feature: sync. App: Stockist app. Rules: STK-01, INV-01 (shelf photos travel with each receive).
 */
import { File, Paths } from "expo-file-system";
import * as ImagePicker from "expo-image-picker";
import { Platform } from "react-native";

/** A photo saved on the phone, waiting to upload. */
export interface SavedPhoto {
  readonly uri: string;
  readonly mimeType: string;
}

/** Copies a just-taken photo somewhere it survives restarts. */
export async function keepPhoto(photo: { uri: string; mimeType?: string | null }): Promise<SavedPhoto> {
  const mimeType = photo.mimeType ?? "image/jpeg";
  if (Platform.OS === "web") {
    const blob = await (await fetch(photo.uri)).blob();
    const dataUrl = await new Promise<string>((resolve, reject) => {
      const reader = new FileReader();
      reader.onload = () => resolve(String(reader.result));
      reader.onerror = () => reject(reader.error ?? new Error("Could not read the photo"));
      reader.readAsDataURL(blob);
    });
    return { uri: dataUrl, mimeType };
  }
  const target = new File(Paths.document, `stock-photo-${Date.now()}.jpg`);
  await new File(photo.uri).copy(target);
  return { uri: target.uri, mimeType };
}

/** Deletes a kept photo once the server has it. */
export function forgetPhoto(photo: SavedPhoto): void {
  if (Platform.OS === "web") return;
  try {
    new File(photo.uri).delete();
  } catch {
    // Already gone: nothing to clean up.
  }
}

/**
 * Opens the camera (the photo library on web, where there is no camera app) and keeps the photo.
 * Returns "denied" when the camera isn't allowed and undefined when the stockist cancels.
 */
export async function capturePhoto(): Promise<SavedPhoto | "denied" | undefined> {
  const options = { mediaTypes: ["images" as const], quality: 0.6 };
  const result =
    Platform.OS === "web"
      ? await ImagePicker.launchImageLibraryAsync(options)
      : await ImagePicker.requestCameraPermissionsAsync().then((p) =>
          p.granted ? ImagePicker.launchCameraAsync(options) : undefined,
        );
  if (!result) return "denied";
  const asset = result.canceled ? undefined : result.assets[0];
  return asset ? keepPhoto(asset) : undefined;
}
