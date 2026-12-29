// The link in the QR code. The part after # never leaves the device that opens it, so no server sees it.

const PAGE = "https://hushpod.app/link";

/** The app reads "<session>.<public key>" from it. A phone without the app gets a page about HushPod instead. */
export function pairingLink(sessionId, publicKeyBase64) {
  const key = publicKeyBase64.replaceAll("+", "-").replaceAll("/", "_").replace(/=+$/, "");
  return `${PAGE}#${sessionId}.${key}`;
}
