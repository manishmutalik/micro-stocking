/**
 * Root component of the stockist app. Applicants see the `apply` flow (K7). Approved stockists go
 * straight to home, even offline (STK-01): their session is kept on the phone. From home they open
 * `pack` (K3), `handover` (K4), `receive` (K2), `count`, `availability` (K5) and `earnings` (K6). A small screen stack
 * stands in for Expo Router (ADR 0015): every screen is one level below home.
 */
import { StatusBar } from "expo-status-bar";
import { useEffect, useState } from "react";
import { ApplyFlow, type ApprovedStockist } from "./features/apply/ApplyFlow";
import { clearToken } from "./features/apply/session";
import { AvailabilityScreen } from "./features/availability/AvailabilityScreen";
import { CountScreen } from "./features/count/CountScreen";
import { dispatchStrings } from "./features/dispatch/strings";
import { EarningsScreen } from "./features/earnings/EarningsScreen";
import { earningsStrings } from "./features/earnings/strings";
import { HandoverScreen } from "./features/handover/HandoverScreen";
import { HomeScreen, type HomeTarget } from "./features/home/HomeScreen";
import { PackScreen } from "./features/pack/PackScreen";
import { ReceiveScreen } from "./features/receive/ReceiveScreen";
import { stockStrings } from "./features/stock/strings";
import { cache, type StockistSession } from "./features/sync/cache";
import { useSync } from "./features/sync/useSync";

type Screen = "home" | HomeTarget;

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
  const d = session ? dispatchStrings[session.language] : dispatchStrings.en;
  const e = earningsStrings[session?.language ?? "en"];
  const home = () => setScreen("home");
  return (
    <>
      {!session ? (
        <ApplyFlow onApproved={approved} />
      ) : screen === "pack" ? (
        <PackScreen session={session} t={t} d={d} sync={sync} onBack={home} />
      ) : screen === "handover" ? (
        <HandoverScreen session={session} t={t} d={d} sync={sync} onBack={home} />
      ) : screen === "availability" ? (
        <AvailabilityScreen session={session} t={t} d={d} onBack={home} />
      ) : screen === "earnings" ? (
        <EarningsScreen session={session} t={t} e={e} onBack={home} />
      ) : screen === "receive" ? (
        <ReceiveScreen session={session} t={t} sync={sync} onBack={home} />
      ) : screen === "count" ? (
        <CountScreen session={session} t={t} sync={sync} onBack={home} />
      ) : (
        <HomeScreen session={session} t={t} d={d} e={e} sync={sync} onOpen={setScreen} onSignOut={signOut} />
      )}
      <StatusBar style="dark" />
    </>
  );
}
