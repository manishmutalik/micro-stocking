/**
 * The stockist's token, kept in the phone's secure storage (browser storage on web, for local
 * development), and a typed backend client that carries it.
 *
 * Feature: apply. App: Stockist app. Rules: IDN-03 (the token scopes calls to this stockist).
 */
import { createApiClient, type ApiError } from "@microstock/api-client";
import * as SecureStore from "expo-secure-store";
import { Platform } from "react-native";

/** Where the backend runs (on a phone, your computer's LAN address). */
export const backendUrl = process.env.EXPO_PUBLIC_BACKEND_URL ?? "http://localhost:8080";

const TOKEN_KEY = "stockist_token";

/** The saved token, if signed in. */
export async function loadToken(): Promise<string | undefined> {
  if (Platform.OS === "web") return globalThis.localStorage?.getItem(TOKEN_KEY) ?? undefined;
  return (await SecureStore.getItemAsync(TOKEN_KEY)) ?? undefined;
}

/** Saves the token after sign-in or refresh. */
export async function saveToken(token: string): Promise<void> {
  if (Platform.OS === "web") globalThis.localStorage?.setItem(TOKEN_KEY, token);
  else await SecureStore.setItemAsync(TOKEN_KEY, token);
}

/** Forgets the token (sign out). */
export async function clearToken(): Promise<void> {
  if (Platform.OS === "web") globalThis.localStorage?.removeItem(TOKEN_KEY);
  else await SecureStore.deleteItemAsync(TOKEN_KEY);
}

/** A typed client; with a token when given one. */
export function api(token?: string) {
  return createApiClient({ baseUrl: backendUrl, getToken: () => token });
}

/** The plain-language message from a backend error body, or the fallback. */
export function messageOf(error: unknown, fallback: string): string {
  const message = (error as Partial<ApiError> | undefined)?.message;
  return typeof message === "string" && message.length > 0 ? message : fallback;
}

/**
 * Uploads a document photo for one check (multipart `PUT /api/v1/stockists/{id}/documents/{check}`).
 * The backend encrypts it before storing it (IDN-04).
 *
 * @returns the error message, or undefined on success
 */
export async function uploadDocument(
  token: string,
  stockistId: string,
  check: string,
  photo: { uri: string; mimeType?: string | null; fileName?: string | null },
  fallbackError: string,
): Promise<string | undefined> {
  const body = new FormData();
  const name = photo.fileName ?? `${check.toLowerCase()}.jpg`;
  const type = photo.mimeType ?? "image/jpeg";
  if (Platform.OS === "web") {
    body.append("file", await (await fetch(photo.uri)).blob(), name);
  } else {
    // React Native's FormData takes a file descriptor object instead of a Blob.
    body.append("file", { uri: photo.uri, name, type } as unknown as Blob);
  }
  const response = await fetch(`${backendUrl}/api/v1/stockists/${stockistId}/documents/${check}`, {
    method: "PUT",
    headers: { Authorization: `Bearer ${token}` },
    body,
  }).catch(() => undefined);
  if (response?.ok) return undefined;
  return messageOf(await response?.json().catch(() => undefined), fallbackError);
}
