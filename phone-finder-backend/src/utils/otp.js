import { createHash, randomInt, timingSafeEqual } from "node:crypto";

export function generateOtp() {
  return String(randomInt(100000, 1000000));
}

export function hashOtp(code) {
  return createHash("sha256").update(String(code)).digest("hex");
}

export function verifyOtp(code, expectedHash) {
  const actual = Buffer.from(hashOtp(code), "hex");
  const expected = Buffer.from(expectedHash, "hex");
  return actual.length === expected.length && timingSafeEqual(actual, expected);
}
