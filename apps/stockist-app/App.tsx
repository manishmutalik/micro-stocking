/** Root component of the stockist app. Expo Router and the feature screens arrive in step 3. */
import { StatusBar } from "expo-status-bar";
import { HomeScreen } from "./features/home/HomeScreen";

/** Renders the home screen. */
export default function App() {
  return (
    <>
      <HomeScreen />
      <StatusBar style="dark" />
    </>
  );
}
