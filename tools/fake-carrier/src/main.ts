// Starts the fake carrier. Port 4010 by default (PORT to change).
import { configFromEnv, createFakeCarrier } from "./server.ts";

const port = Number(process.env.PORT ?? 4010);
createFakeCarrier(configFromEnv()).listen(port, () => console.log(`fake-carrier listening on :${port}`));
