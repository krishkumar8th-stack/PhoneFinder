import test from "node:test";
import assert from "node:assert/strict";
import mongoose from "mongoose";
import Device from "../src/models/Device.js";
import User from "../src/models/User.js";
import RelayPreference from "../src/models/RelayPreference.js";
import RelaySighting from "../src/models/RelaySighting.js";

test("community relay is disabled by default", () => {
  const preference = new RelayPreference({ userId: new mongoose.Types.ObjectId() });
  assert.equal(preference.enabled, false);
});

test("relay sighting schema accepts valid bounded location and signal data", async () => {
  const sighting = new RelaySighting({
    deviceId: new mongoose.Types.ObjectId(),
    beaconToken: "0123456789abcdef01234567",
    relayUserId: new mongoose.Types.ObjectId(),
    latitude: 28.6139,
    longitude: 77.2090,
    rssi: -64,
    accuracyMeters: 18
  });
  await assert.doesNotReject(() => sighting.validate());
  assert.ok(sighting.expiresAt.getTime() > Date.now());
});

test("relay sighting rejects invalid coordinates and RSSI", async () => {
  const sighting = new RelaySighting({
    deviceId: new mongoose.Types.ObjectId(),
    beaconToken: "0123456789abcdef01234567",
    relayUserId: new mongoose.Types.ObjectId(),
    latitude: 120,
    longitude: 190,
    rssi: 12,
    accuracyMeters: -4
  });
  await assert.rejects(() => sighting.validate());
});

test("device beacon token is hidden from normal query projections", () => {
  assert.equal(Device.schema.path("beaconToken").options.select, false);
  assert.equal(Device.schema.path("beaconToken").options.maxlength, 24);
  const beaconIndex = Device.schema.indexes().find(([fields]) => fields.beaconToken === 1);
  assert.equal(beaconIndex[1].unique, true);
  assert.equal(beaconIndex[1].partialFilterExpression.beaconToken.$type, "string");
});


test("registered devices have unique-series and private recovery-code schema fields", async () => {
  assert.equal(Device.schema.path("seriesId").options.unique, true);
  assert.equal(Device.schema.path("seriesId").options.sparse, true);
  assert.equal(Device.schema.path("securityCodeHash").options.select, false);
  const device = new Device({ ownerId: new mongoose.Types.ObjectId(), deviceKey: "android-device-key-123", deviceName: "Test phone" });
  await device.validate();
  assert.match(device.seriesId, /^PFS-[A-F0-9]{4}-[A-F0-9]{4}-[A-F0-9]{4}$/);
});
