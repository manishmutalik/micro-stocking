// Calls to the Micro Stockist backend's Shopify endpoints (/api/v1/shopify/app/...). Every call carries the
// app secret; the backend refuses anything without it.

/** A backend answer: status and JSON body (or text when it isn't JSON). */
export interface BackendResponse {
  status: number;
  body: unknown;
}

/** Talks to the backend on behalf of this app. */
export class Backend {
  private readonly baseUrl: string;
  private readonly secret: string;

  constructor(baseUrl: string, secret: string) {
    this.baseUrl = baseUrl;
    this.secret = secret;
  }

  /** Sends [body] (an object, raw bytes or nothing) to /api/v1/shopify/app/[path]. */
  async call(
    method: string,
    path: string,
    body?: unknown,
    headers: Record<string, string> = {},
  ): Promise<BackendResponse> {
    const raw = body instanceof Uint8Array || typeof body === "string";
    const response = await fetch(`${this.baseUrl}/api/v1/shopify/app/${path}`, {
      method,
      headers: {
        "X-Microstock-App-Secret": this.secret,
        ...(body === undefined ? {} : { "Content-Type": "application/json" }),
        ...headers,
      },
      body:
        body === undefined
          ? undefined
          : raw
            ? (body as NonNullable<RequestInit["body"]>)
            : JSON.stringify(body),
    });
    const text = await response.text();
    let parsed: unknown = text;
    try {
      parsed = text ? JSON.parse(text) : null;
    } catch {
      // not JSON: keep the text
    }
    return { status: response.status, body: parsed };
  }
}
