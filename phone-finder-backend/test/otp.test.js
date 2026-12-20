import test from "node:test";
import assert from "node:assert/strict";
import { generateOtp, hashOtp, verifyOtp } from "../src/utils/otp.js";

test("generated OTP is a six digit string", () => {
  const code = generateOtp();
  assert.match(code, /^\d{6}$/);
});

test("OTP hash verifies only the original code", () => {
  const hash = hashOtp("123456");
  assert.equal(verifyOtp("123456", hash), true);
  assert.equal(verifyOtp("654321", hash), false);
});
