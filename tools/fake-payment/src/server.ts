/**
 * Fake payment gateway for local development and tests (Module 7, PAY-06, ORD-02).
 *
 * Mimics the shape of a typical Indian payment gateway: create an order, simulate the customer
 * paying by UPI or card (success or failure), refund, and signed webhooks for every outcome.
 * Prepaid only: there is no cash-on-delivery method (ORD-02). It is generic on purpose, so the
 * backend's PaymentGateway interface can be exercised without choosing who collects payments
 * (PAY-07 is an open decision).
 */
import { randomUUID } from "node:crypto";
import { createServer, type Server } from "node:http";
import { deliverWebhook, readJson, sendJson } from "./http.ts";

interface GatewayOrder {
  orderId: string;
  amountPaise: number;
  currency: "INR";
  receipt?: string;
  status: "CREATED" | "PAID" | "FAILED";
  paymentId?: string;
}

interface Payment {
  paymentId: string;
  orderId: string;
  amountPaise: number;
  method: "upi" | "card";
  status: "CAPTURED" | "FAILED";
  refundedPaise: number;
}

/** Configuration read from the environment. */
export interface FakePaymentConfig {
  readonly webhookUrl?: string;
  readonly webhookSecret: string;
}

/** Reads the configuration from environment variables. */
export function configFromEnv(env = process.env): FakePaymentConfig {
  return {
    webhookUrl: env.FAKE_PAYMENT_WEBHOOK_URL,
    webhookSecret: env.FAKE_PAYMENT_WEBHOOK_SECRET ?? "fake-payment-secret",
  };
}

/** Creates the fake gateway HTTP server (not yet listening). */
export function createFakePaymentGateway(config: FakePaymentConfig): Server {
  const orders = new Map<string, GatewayOrder>();
  const payments = new Map<string, Payment>();
  const idempotent = new Map<string, unknown>();

  const webhook = (type: string, data: unknown) =>
    deliverWebhook(config.webhookUrl, config.webhookSecret, randomUUID(), {
      type,
      data,
      at: new Date().toISOString(),
    });

  return createServer(async (req, res) => {
    try {
      const url = new URL(req.url ?? "/", "http://localhost");
      const parts = url.pathname.split("/").filter(Boolean);
      const key =
        typeof req.headers["idempotency-key"] === "string" ? req.headers["idempotency-key"] : undefined;
      if (req.method === "GET" && url.pathname === "/health") return sendJson(res, 200, { status: "UP" });

      if (req.method === "POST" && url.pathname === "/v1/orders") {
        if (!key) return sendJson(res, 400, { error: "Idempotency-Key header required" });
        if (idempotent.has(`order:${key}`)) return sendJson(res, 200, idempotent.get(`order:${key}`));
        const body = await readJson(req);
        const amount = body.amountPaise;
        // PAY-01: amounts are whole paise.
        if (typeof amount !== "number" || !Number.isInteger(amount) || amount <= 0) {
          return sendJson(res, 400, { error: "amountPaise must be a positive whole number" });
        }
        const order: GatewayOrder = {
          orderId: `order_${randomUUID()}`,
          amountPaise: amount,
          currency: "INR",
          receipt: typeof body.receipt === "string" ? body.receipt : undefined,
          status: "CREATED",
        };
        orders.set(order.orderId, order);
        idempotent.set(`order:${key}`, order);
        return sendJson(res, 201, order);
      }

      if (req.method === "POST" && parts[1] === "orders" && parts[3] === "pay") {
        const order = orders.get(parts[2] ?? "");
        if (!order) return sendJson(res, 404, { error: "order not found" });
        if (order.status !== "CREATED")
          return sendJson(res, 409, { error: `order is already ${order.status}` });
        const body = await readJson(req);
        const method = body.method === "card" ? "card" : "upi";
        const succeeded = body.outcome !== "failure";
        const payment: Payment = {
          paymentId: `pay_${randomUUID()}`,
          orderId: order.orderId,
          amountPaise: order.amountPaise,
          method,
          status: succeeded ? "CAPTURED" : "FAILED",
          refundedPaise: 0,
        };
        payments.set(payment.paymentId, payment);
        order.status = succeeded ? "PAID" : "FAILED";
        order.paymentId = payment.paymentId;
        await webhook(succeeded ? "payment.captured" : "payment.failed", payment);
        return sendJson(res, 200, payment);
      }

      if (req.method === "GET" && parts[1] === "payments" && parts.length === 3) {
        const payment = payments.get(parts[2] ?? "");
        return payment ? sendJson(res, 200, payment) : sendJson(res, 404, { error: "payment not found" });
      }

      if (req.method === "POST" && parts[1] === "payments" && parts[3] === "refunds") {
        if (!key) return sendJson(res, 400, { error: "Idempotency-Key header required" });
        if (idempotent.has(`refund:${key}`)) return sendJson(res, 200, idempotent.get(`refund:${key}`));
        const payment = payments.get(parts[2] ?? "");
        if (!payment || payment.status !== "CAPTURED")
          return sendJson(res, 404, { error: "captured payment not found" });
        const body = await readJson(req);
        const amount =
          typeof body.amountPaise === "number"
            ? body.amountPaise
            : payment.amountPaise - payment.refundedPaise;
        if (
          !Number.isInteger(amount) ||
          amount <= 0 ||
          amount > payment.amountPaise - payment.refundedPaise
        ) {
          return sendJson(res, 400, {
            error: "refund amount must be whole paise and not exceed the unrefunded amount",
          });
        }
        payment.refundedPaise += amount;
        const refund = {
          refundId: `rfnd_${randomUUID()}`,
          paymentId: payment.paymentId,
          amountPaise: amount,
          status: "PROCESSED",
        };
        idempotent.set(`refund:${key}`, refund);
        await webhook("refund.processed", refund);
        return sendJson(res, 201, refund);
      }

      return sendJson(res, 404, { error: "not found" });
    } catch (error) {
      return sendJson(res, 500, { error: (error as Error).message });
    }
  });
}
