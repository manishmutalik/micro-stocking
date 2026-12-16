/**
 * Words for the apply screens in English, Hindi and Marathi (STK-02: the app supports all three).
 * Few words, plain language.
 *
 * TODO(review: a native speaker should check the Hindi and Marathi wording before launch).
 *
 * Feature: apply. App: Stockist app. Rules: STK-02.
 */

/** A supported language, as the backend stores it (`preferredLanguage`). */
export type Language = "en" | "hi" | "mr";

/** Language names, each in its own script. */
export const languageNames: Record<Language, string> = { en: "English", hi: "हिंदी", mr: "मराठी" };

const en = {
  title: "Become a stockist",
  tagline: "Earn from home, a few hours a day",
  phoneLabel: "Mobile number",
  sendCode: "Send code",
  codeSent: "We sent a code to",
  codeLabel: "Code from SMS",
  devCode: "Development code:",
  continue: "Continue",
  nameLabel: "Your name",
  addressLabel: "Home address",
  storageLabel: "Where will you keep the stock?",
  storageHint: "For example: a cupboard in the spare room",
  useLocation: "Use my current location",
  locationSaved: "Location saved",
  locationNeeded: "Please allow location so we can check your area.",
  apply: "Apply",
  progress: (done: number, total: number) => `${done} of ${total} done`,
  tapToPhotograph: "Tap a row to photograph the document",
  done: "Done",
  inReview: "In review",
  upload: "Upload",
  uploadAgain: "Upload again",
  weHelp: "We'll help",
  uploading: "Uploading…",
  approvedTitle: "You're approved!",
  approvedBody: "Welcome. We will call you to arrange your first stock delivery.",
  rejectedTitle: "Application not approved",
  suspendedTitle: "Your account is paused",
  refresh: "Refresh",
  signOut: "Sign out",
  cameraNeeded: "Please allow the camera to photograph your documents.",
  error: "Something went wrong. Please try again.",
  checks: {
    ID_PROOF: "ID proof",
    ADDRESS_PROOF: "Address proof",
    POLICE_VERIFICATION: "Police verification",
    SOCIETY_NOC: "Society NOC",
    FSSAI_REGISTRATION: "FSSAI registration",
  },
};

/** All words on the apply screens. */
export type Strings = typeof en;

const hi: Strings = {
  title: "स्टॉकिस्ट बनें",
  tagline: "घर से कमाएँ, दिन में कुछ घंटे",
  phoneLabel: "मोबाइल नंबर",
  sendCode: "कोड भेजें",
  codeSent: "हमने कोड भेजा है",
  codeLabel: "SMS वाला कोड",
  devCode: "डेवलपमेंट कोड:",
  continue: "आगे बढ़ें",
  nameLabel: "आपका नाम",
  addressLabel: "घर का पता",
  storageLabel: "स्टॉक कहाँ रखेंगे?",
  storageHint: "जैसे: खाली कमरे की अलमारी",
  useLocation: "मेरी मौजूदा लोकेशन लें",
  locationSaved: "लोकेशन सेव हो गई",
  locationNeeded: "कृपया लोकेशन की अनुमति दें ताकि हम आपका इलाका देख सकें।",
  apply: "आवेदन करें",
  progress: (done, total) => `${total} में से ${done} पूरे`,
  tapToPhotograph: "दस्तावेज़ की फ़ोटो लेने के लिए लाइन पर टैप करें",
  done: "पूरा",
  inReview: "जाँच में",
  upload: "अपलोड करें",
  uploadAgain: "फिर से अपलोड करें",
  weHelp: "हम मदद करेंगे",
  uploading: "अपलोड हो रहा है…",
  approvedTitle: "आपको मंज़ूरी मिल गई!",
  approvedBody: "स्वागत है। पहला स्टॉक भेजने के लिए हम आपको फ़ोन करेंगे।",
  rejectedTitle: "आवेदन मंज़ूर नहीं हुआ",
  suspendedTitle: "आपका खाता रुका हुआ है",
  refresh: "रीफ़्रेश करें",
  signOut: "साइन आउट",
  cameraNeeded: "दस्तावेज़ों की फ़ोटो लेने के लिए कैमरा की अनुमति दें।",
  error: "कुछ गड़बड़ हुई। कृपया फिर से कोशिश करें।",
  checks: {
    ID_PROOF: "पहचान पत्र",
    ADDRESS_PROOF: "पते का प्रमाण",
    POLICE_VERIFICATION: "पुलिस वेरिफ़िकेशन",
    SOCIETY_NOC: "सोसाइटी NOC",
    FSSAI_REGISTRATION: "FSSAI रजिस्ट्रेशन",
  },
};

const mr: Strings = {
  title: "स्टॉकिस्ट व्हा",
  tagline: "घरून कमवा, दिवसातून काही तास",
  phoneLabel: "मोबाइल नंबर",
  sendCode: "कोड पाठवा",
  codeSent: "आम्ही कोड पाठवला आहे",
  codeLabel: "SMS मधील कोड",
  devCode: "डेव्हलपमेंट कोड:",
  continue: "पुढे चला",
  nameLabel: "तुमचे नाव",
  addressLabel: "घराचा पत्ता",
  storageLabel: "स्टॉक कुठे ठेवणार?",
  storageHint: "उदा.: रिकाम्या खोलीतील कपाट",
  useLocation: "माझे सध्याचे लोकेशन वापरा",
  locationSaved: "लोकेशन सेव्ह झाले",
  locationNeeded: "तुमचा परिसर तपासण्यासाठी कृपया लोकेशनची परवानगी द्या.",
  apply: "अर्ज करा",
  progress: (done, total) => `${total} पैकी ${done} पूर्ण`,
  tapToPhotograph: "कागदपत्राचा फोटो घेण्यासाठी ओळीवर टॅप करा",
  done: "पूर्ण",
  inReview: "तपासणीत",
  upload: "अपलोड करा",
  uploadAgain: "पुन्हा अपलोड करा",
  weHelp: "आम्ही मदत करू",
  uploading: "अपलोड होत आहे…",
  approvedTitle: "तुम्हाला मंजुरी मिळाली!",
  approvedBody: "स्वागत आहे. पहिला स्टॉक पाठवण्यासाठी आम्ही तुम्हाला फोन करू.",
  rejectedTitle: "अर्ज मंजूर झाला नाही",
  suspendedTitle: "तुमचे खाते थांबवले आहे",
  refresh: "रिफ्रेश करा",
  signOut: "साइन आउट",
  cameraNeeded: "कागदपत्रांचे फोटो घेण्यासाठी कॅमेऱ्याची परवानगी द्या.",
  error: "काहीतरी चुकले. कृपया पुन्हा प्रयत्न करा.",
  checks: {
    ID_PROOF: "ओळखपत्र",
    ADDRESS_PROOF: "पत्त्याचा पुरावा",
    POLICE_VERIFICATION: "पोलीस पडताळणी",
    SOCIETY_NOC: "सोसायटी NOC",
    FSSAI_REGISTRATION: "FSSAI नोंदणी",
  },
};

/** The words for a language. */
export const strings: Record<Language, Strings> = { en, hi, mr };
