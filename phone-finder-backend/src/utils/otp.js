import { createHmac, randomInt, timingSafeEqual } from "node:crypto";

export function generateOtp() {
  return String(randomInt(100000, 1000000));
}

export function hashOtp(code) {
  const pepper = process.env.OTP_PEPPER;
  if (!pepper || pepper.length < 32) {
    throw new Error("OTP_PEPPER must be set to a separate random secret of at least 32 characters.");
  }
  return createHmac("sha256", pepper).update(String(code)).digest("hex");
}

export function verifyOtp(code, expectedHash) {
  if (typeof expectedHash !== "string" || !/^[a-f0-9]{64}$/i.test(expectedHash)) return false;
  const actual = Buffer.from(hashOtp(code), "hex");
  const expected = Buffer.from(expectedHash, "hex");
  return actual.length === expected.length && timingSafeEqual(actual, expected);
}
