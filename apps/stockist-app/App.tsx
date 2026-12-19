/**
 * Root component of the stockist app. Applicants see the `apply` flow (K7). Approved stockists go
 * straight to home, even offline (STK-01): their session is kept on the phone. From home they open
 * `receive` (K2) and `count`. A small screen stack stands in for Expo Router until the pack and
 * handover screens arrive in step 5 (ADR 0015).
 */
import { StatusBar } from "expo-status-bar";
import { useEffect, useState } from "react";
import { ApplyFlow, type ApprovedStockist } from "./features/apply/ApplyFlow";
import { clearToken } from "./features/apply/session";
import { CountScreen } from "./features/count/CountScreen";
import { HomeScreen } from "./features/home/HomeScreen";
import { ReceiveScreen } from "./features/receive/ReceiveScreen";
import { stockStrings } from "./features/stock/strings";
import { cache, type StockistSession } from "./features/sync/cache";
import { useSync } from "./features/sync/useSync";

type Screen = "home" | "receive" | "count";

/** Renders the apply flow, or the signed-in stockist's screens. */
export default function App() {
  const [session, setSession] = useState<StockistSession | null | undefined>(undefined);
  const [screen, setScreen] = useState<Screen>("home");
  const sync = useSync(session?.token);

  useEffect(() => {
    void cache.session().then(setSession);
  }, []);

  async function approved(stockist: ApprovedStockist) {
    await cache.saveSession(stockist);
    setSession(stockist);
  }

  async function signOut() {
    await cache.clearSession();
    await clearToken();
    setSession(null);
    setScreen("home");
  }

  if (session === undefined) return null;
  const t = session ? stockStrings[session.language] : stockStrings.en;
  return (
    <>
      {!session ? (
        <ApplyFlow onApproved={approved} />
      ) : screen === "receive" ? (
        <ReceiveScreen session={session} t={t} sync={sync} onBack={() => setScreen("home")} />
      ) : screen === "count" ? (
        <CountScreen session={session} t={t} sync={sync} onBack={() => setScreen("home")} />
      ) : (
        <HomeScreen session={session} t={t} sync={sync} onOpen={setScreen} onSignOut={signOut} />
      )}
      <StatusBar style="dark" />
    </>
  );
}
