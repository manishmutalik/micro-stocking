// Starts the fake payment gateway. Port 4020 by default (PORT to change).
import { configFromEnv, createFakePaymentGateway } from "./server.ts";

const port = Number(process.env.PORT ?? 4020);
createFakePaymentGateway(configFromEnv()).listen(port, () =>
  console.log(`fake-payment listening on :${port}`),
);
