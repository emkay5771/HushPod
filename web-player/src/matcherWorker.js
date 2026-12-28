// HushPod Web Player — runs the fingerprint work away from the page, so the page stays responsive.
// Messages in:  { type: "start", phoneFingerprint } then { type: "audio", samples } … then { type: "finish" }
// Messages out: { type: "ready" }, { type: "result", alignment } or { type: "error", message }

import { alignFingerprints } from "./alignment.js";
import { StreamingFingerprinter, parseFingerprintBytes } from "./fingerprint.js";

let phone = null;
let browser = null;
let queue = Promise.resolve();

async function handle(message) {
  if (message.type === "start") {
    phone = await parseFingerprintBytes(message.phoneFingerprint);
    browser = new StreamingFingerprinter({ phases: 10 });
    self.postMessage({ type: "ready" });
  } else if (message.type === "audio") {
    browser.push(message.samples);
    self.postMessage({ type: "ready" }); // Lets the page wait, so decoded audio never piles up.
  } else if (message.type === "finish") {
    self.postMessage({ type: "result", alignment: alignFingerprints(phone, browser.finish()) });
  }
}

self.onmessage = (e) => {
  queue = queue
    .then(() => handle(e.data))
    .catch((err) => self.postMessage({ type: "error", message: String(err?.message || err) }));
};
