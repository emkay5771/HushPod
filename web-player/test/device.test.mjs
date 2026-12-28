import assert from "node:assert/strict";
import { test } from "node:test";
import { APPS, appFor, detectPhone } from "../src/device.js";

const nav = (userAgent, maxTouchPoints = 0) => ({ userAgent, maxTouchPoints });
const MAC = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15";

test("Android phones and tablets are offered the app", () => {
  for (const ua of [
    "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Mobile Safari/537.36",
    "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36",
    "Mozilla/5.0 (Android 15; Mobile; rv:140.0) Gecko/140.0 Firefox/140.0",
  ]) {
    assert.equal(appFor(detectPhone(nav(ua, 5))), APPS.android);
  }
});

test("computers go straight to linking", () => {
  for (const ua of [
    MAC,
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36",
    "Mozilla/5.0 (X11; CrOS x86_64 14541.0.0) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36",
  ]) {
    assert.equal(detectPhone(nav(ua)), null);
    assert.equal(appFor(detectPhone(nav(ua))), null);
  }
});

test("iPhones and iPads are recognized, and get the page once there's an app for them", () => {
  const iphone = nav("Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1", 5);
  assert.equal(detectPhone(iphone), "ios");
  assert.equal(detectPhone(nav(MAC, 5)), "ios");
  assert.equal(appFor("ios"), null);
  const ios = { store: "the App Store", url: "https://example.com", needs: "iOS 18 or newer" };
  assert.equal(appFor("ios", { ...APPS, ios }), ios);
});
