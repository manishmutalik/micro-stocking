/**
 * Fake carrier server for local development and contract tests (Module 6, DLV-03, DLV-05).
 *
 * Behaves like a simple third-party carrier: quotes, idempotent bookings, cancellation and
 * signed status webhooks. Advance a booking by hand with `POST /v1/bookings/:id/advance` to
 * simulate pickup, delivery or a failed delivery. Prices are the fake carrier's own, configurable
 * by environment variable; they are not Business settings.
 */
import { randomUUID } from "node:crypto";
import { createServer, type Server } from "node:http";
import { deliverWebhook, readJson, sendJson } from "./http.ts";

/** Booking statuses in order; FAILED and CANCELLED end a booking early. */
export const STATUS_FLOW = ["BOOKED", "PICKED_UP", "OUT_FOR_DELIVERY", "DELIVERED"] as const;
type Status = (typeof STATUS_FLOW)[number] | "FAILED" | "CANCELLED";

interface Booking {
  bookingId: string;
  status: Status;
  pricePaise: number;
  drops: number;
  events: { eventId: string; status: Status; at: string }[];
}

/** Configuration read from the environment. */
export interface FakeCarrierConfig {
  readonly basePricePaise: number;
  readonly perDropPaise: number;
  readonly webhookUrl?: string;
  readonly webhookSecret: string;
}

/** Reads the configuration from environment variables. */
export function configFromEnv(env = process.env): FakeCarrierConfig {
  return {
    basePricePaise: Number(env.FAKE_CARRIER_BASE_PRICE_PAISE ?? 6000),
    perDropPaise: Number(env.FAKE_CARRIER_PER_DROP_PAISE ?? 1500),
    webhookUrl: env.FAKE_CARRIER_WEBHOOK_URL,
    webhookSecret: env.FAKE_CARRIER_WEBHOOK_SECRET ?? "fake-carrier-secret",
  };
}

/** Creates the fake carrier HTTP server (not yet listening). */
export function createFakeCarrier(config: FakeCarrierConfig): Server {
  const bookings = new Map<string, Booking>();
  const byIdempotencyKey = new Map<string, string>();
  const price = (drops: number) => config.basePricePaise + config.perDropPaise * Math.max(drops - 1, 0);

  return createServer(async (req, res) => {
    try {
      const url = new URL(req.url ?? "/", "http://localhost");
      const parts = url.pathname.split("/").filter(Boolean);
      if (req.method === "GET" && url.pathname === "/health") return sendJson(res, 200, { status: "UP" });

      if (req.method === "POST" && url.pathname === "/v1/quotes") {
        const body = await readJson(req);
        const drops = Array.isArray(body.drops) ? body.drops.length : 1;
        return sendJson(res, 200, {
          quoteId: randomUUID(),
          pricePaise: price(drops),
          etaMinutes: 35,
          supportsMultiDrop: true,
        });
      }

      if (req.method === "POST" && url.pathname === "/v1/bookings") {
        const key = req.headers["idempotency-key"];
        if (typeof key !== "string" || !key)
          return sendJson(res, 400, { error: "Idempotency-Key header required" });
        const existing = byIdempotencyKey.get(key);
        if (existing) return sendJson(res, 200, bookings.get(existing));
        const body = await readJson(req);
        const drops = Array.isArray(body.drops) ? body.drops.length : 1;
        const booking: Booking = {
          bookingId: randomUUID(),
          status: "BOOKED",
          pricePaise: price(drops),
          drops,
          events: [],
        };
        bookings.set(booking.bookingId, booking);
        byIdempotencyKey.set(key, booking.bookingId);
        return sendJson(res, 201, booking);
      }

      const booking =
        parts[0] === "v1" && parts[1] === "bookings" && parts[2] ? bookings.get(parts[2]) : undefined;
      if (parts[1] === "bookings" && !booking) return sendJson(res, 404, { error: "booking not found" });

      if (booking && req.method === "GET" && parts.length === 3) return sendJson(res, 200, booking);

      if (booking && req.method === "POST" && parts[3] === "cancel") {
        if (booking.status !== "BOOKED")
          return sendJson(res, 409, { error: `cannot cancel a ${booking.status} booking` });
        await transition(booking, "CANCELLED");
        return sendJson(res, 200, booking);
      }

      if (booking && req.method === "POST" && parts[3] === "advance") {
        const target = url.searchParams.get("to");
        const next =
          target === "FAILED" ? "FAILED" : STATUS_FLOW[STATUS_FLOW.indexOf(booking.status as never) + 1];
        if (!next || booking.status === "FAILED" || booking.status === "CANCELLED") {
          return sendJson(res, 409, { error: `booking is already ${booking.status}` });
        }
        await transition(booking, next);
        return sendJson(res, 200, booking);
      }

      return sendJson(res, 404, { error: "not found" });
    } catch (error) {
      return sendJson(res, 500, { error: (error as Error).message });
    }
  });

  async function transition(booking: Booking, status: Status): Promise<void> {
    const event = { eventId: randomUUID(), status, at: new Date().toISOString() };
    booking.status = status;
    booking.events.push(event);
    await deliverWebhook(config.webhookUrl, config.webhookSecret, event.eventId, {
      ...event,
      bookingId: booking.bookingId,
      // DLV-02: delivered events carry a proof-of-delivery photo reference.
      proofPhotoUrl:
        status === "DELIVERED" ? `https://fake-carrier.local/pod/${booking.bookingId}.jpg` : undefined,
    });
  }
}
