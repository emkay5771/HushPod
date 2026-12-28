// Which phone this is, and whether HushPod has an app for it.

/** To offer the iPhone app once it's out, add `ios: { store: "the App Store", url: "…", needs: "…" }`. */
export const APPS = {
  android: {
    store: "Google Play",
    url: "https://play.google.com/store/apps/details?id=app.hushpod",
    needs: "Android 14 or newer",
  },
};

/** "android", "ios", or null for a computer. */
export function detectPhone(nav = navigator) {
  const ua = nav.userAgent || "";
  if (/Android/i.test(ua)) return "android";
  if (/iPhone|iPad|iPod/.test(ua)) return "ios";
  // iPads say they're a Mac, but no Mac has a touch screen.
  if (/Macintosh/.test(ua) && nav.maxTouchPoints > 1) return "ios";
  return null;
}

/** The app to offer before the web player, or null when there isn't one for this device. */
export function appFor(phone, apps = APPS) {
  return (phone && apps[phone]) || null;
}
