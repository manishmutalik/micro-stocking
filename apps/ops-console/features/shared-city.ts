/**
 * The city the console works in. The pilot has one city (Pune); with more, a city picker sets it.
 *
 * App: Ops console.
 */
import "server-only";
import { backend } from "@/lib/session";

/** The first city the backend knows, with its time zone. */
export async function currentCity(): Promise<{ id: string; name: string; timezone: string } | undefined> {
  const api = await backend();
  const { data } = await api.GET("/api/v1/cities", { cache: "no-store" });
  const city = data?.[0];
  return city ? { id: city.id, name: city.name, timezone: city.timezone } : undefined;
}
