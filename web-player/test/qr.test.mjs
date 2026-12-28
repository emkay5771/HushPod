import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import { renderQrSvg } from "../src/qr.js";

// The phone's tests read the same file with the scanner's own QR library.
const shared = JSON.parse(readFileSync(new URL("../../shared/qr-test-case.json", import.meta.url), "utf-8"));

export function modulesOf(svg, margin = 2) {
  const dim = Number(/viewBox="0 0 (\d+)/.exec(svg)[1]) - margin * 2;
  const rows = Array.from({ length: dim }, () => new Array(dim).fill("0"));
  for (const [, x, y] of svg.matchAll(/M(\d+),(\d+)h1v1h-1z/g)) rows[y - margin][x - margin] = "1";
  return rows.map((r) => r.join(""));
}

test("the pairing QR code is the one the phone's tests can read", () => {
  assert.deepEqual(modulesOf(renderQrSvg(shared.text)), shared.modules);
});
