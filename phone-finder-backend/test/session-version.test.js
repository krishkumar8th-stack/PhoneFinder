import test from "node:test";
import assert from "node:assert/strict";
import { isSessionVersionCurrent } from "../src/middleware/auth.js";

test("legacy sessions remain valid before any password change", () => {
  assert.equal(isSessionVersionCurrent(undefined, 0), true);
});

test("password changes revoke older session versions", () => {
  assert.equal(isSessionVersionCurrent(0, 1), false);
  assert.equal(isSessionVersionCurrent(1, 1), true);
});

test("invalid token version types are rejected", () => {
  assert.equal(isSessionVersionCurrent("1", 1), false);
  assert.equal(isSessionVersionCurrent(-1, 1), false);
});
