/**
 * Words for the earnings screen and its home tile, in English, Hindi and Marathi (STK-02).
 *
 * TODO(review: a native speaker should check the Hindi and Marathi wording before launch).
 *
 * Feature: earnings. App: Stockist app. Rules: STK-02, PAY-05.
 */
import type { Language } from "../apply/strings";

const en = {
  earnings: "My earnings",
  tile: "See this month's pay",
  monthTitle: (month: string) => `${month} earnings`,
  locale: "en-IN",
  previous: "Previous month",
  next: "Next month",
  netPay: "You get",
  soFar: "So far this month",
  estimate: "This can still change until the month is paid.",
  paidOn: (day: string) => `Paid on ${day}`,
  onItsWay: "Being paid",
  retainer: "Monthly pay",
  orders: (n: number, each: string) => `Orders packed (${n} × ${each})`,
  bonus: (n: number, each: string) => `Accuracy bonus (${n} × ${each})`,
  storage: (n: number) => `Storage (${n} units)`,
  topUp: "First month top-up",
  tds: (rate: string) => `Tax kept back, TDS (${rate})`,
  accuracy: "Stock accuracy",
  onTime: "Packed on time",
  noScore: "–",
  bonusEarned: "Bonus earned ✓",
  bonusNeeds: (accuracy: string, onTime: string) =>
    `For the bonus: ${accuracy} stock accuracy and ${onTime} packed on time.`,
  countNeeded: "Do a stock count this month to get the bonus.",
  savedCopy: "No internet. This is the last saved copy.",
};

/** Every text of the earnings screen. */
export type EarningsStrings = typeof en;

const hi: EarningsStrings = {
  earnings: "मेरी कमाई",
  tile: "इस महीने की कमाई देखें",
  monthTitle: (month) => `${month} की कमाई`,
  locale: "hi-IN-u-nu-latn",
  previous: "पिछला महीना",
  next: "अगला महीना",
  netPay: "आपको मिलेंगे",
  soFar: "इस महीने अब तक",
  estimate: "भुगतान होने तक यह रकम बदल सकती है।",
  paidOn: (day) => `${day} को भुगतान हुआ`,
  onItsWay: "भुगतान हो रहा है",
  retainer: "मासिक भुगतान",
  orders: (n, each) => `पैक किए ऑर्डर (${n} × ${each})`,
  bonus: (n, each) => `सही स्टॉक का बोनस (${n} × ${each})`,
  storage: (n) => `स्टोरेज (${n} यूनिट)`,
  topUp: "पहले महीने की अतिरिक्त रकम",
  tds: (rate) => `काटा गया टैक्स, TDS (${rate})`,
  accuracy: "स्टॉक की सटीकता",
  onTime: "समय पर पैक",
  noScore: "–",
  bonusEarned: "बोनस मिला ✓",
  bonusNeeds: (accuracy, onTime) => `बोनस के लिए: ${accuracy} सही स्टॉक और ${onTime} समय पर पैकिंग।`,
  countNeeded: "बोनस के लिए इस महीने स्टॉक गिनें।",
  savedCopy: "इंटरनेट नहीं है। यह पिछली सेव की गई जानकारी है।",
};

const mr: EarningsStrings = {
  earnings: "माझी कमाई",
  tile: "या महिन्याची कमाई पाहा",
  monthTitle: (month) => `${month} ची कमाई`,
  locale: "mr-IN-u-nu-latn",
  previous: "मागील महिना",
  next: "पुढील महिना",
  netPay: "तुम्हाला मिळतील",
  soFar: "या महिन्यात आतापर्यंत",
  estimate: "पैसे मिळेपर्यंत ही रक्कम बदलू शकते.",
  paidOn: (day) => `${day} रोजी पैसे दिले`,
  onItsWay: "पैसे पाठवत आहोत",
  retainer: "मासिक मानधन",
  orders: (n, each) => `पॅक केलेल्या ऑर्डर (${n} × ${each})`,
  bonus: (n, each) => `अचूक स्टॉकचा बोनस (${n} × ${each})`,
  storage: (n) => `साठवण (${n} युनिट)`,
  topUp: "पहिल्या महिन्याची वाढीव रक्कम",
  tds: (rate) => `कापलेला कर, TDS (${rate})`,
  accuracy: "स्टॉकची अचूकता",
  onTime: "वेळेवर पॅक",
  noScore: "–",
  bonusEarned: "बोनस मिळाला ✓",
  bonusNeeds: (accuracy, onTime) => `बोनससाठी: ${accuracy} अचूक स्टॉक आणि ${onTime} वेळेवर पॅकिंग.`,
  countNeeded: "बोनससाठी या महिन्यात स्टॉक मोजा.",
  savedCopy: "इंटरनेट नाही. ही शेवटची जतन केलेली माहिती आहे.",
};

/** Texts by language. */
export const earningsStrings: Record<Language, EarningsStrings> = { en, hi, mr };
