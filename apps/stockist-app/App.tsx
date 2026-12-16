/**
 * Root component of the stockist app. Applicants see the `apply` flow (K7); approved stockists
 * continue to the home screen. Expo Router replaces this switch when more screens arrive (step 3).
 */
import { StatusBar } from "expo-status-bar";
import { useState } from "react";
import { ApplyFlow } from "./features/apply/ApplyFlow";
import { HomeScreen } from "./features/home/HomeScreen";

/** Renders the apply flow, or home once approved. */
export default function App() {
  const [screen, setScreen] = useState<"apply" | "home">("apply");
  return (
    <>
      {screen === "apply" ? <ApplyFlow onApproved={() => setScreen("home")} /> : <HomeScreen />}
      <StatusBar style="dark" />
    </>
  );
}
