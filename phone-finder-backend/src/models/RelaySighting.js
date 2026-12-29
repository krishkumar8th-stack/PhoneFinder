import mongoose from "mongoose";
const schema = new mongoose.Schema({
  deviceId: { type: mongoose.Schema.Types.ObjectId, ref: "Device", required: true, index: true },
  beaconToken: { type: String, required: true, index: true },
  relayUserId: { type: mongoose.Schema.Types.ObjectId, ref: "User", required: true },
  latitude: { type: Number, required: true, min: -90, max: 90 },
  longitude: { type: Number, required: true, min: -180, max: 180 },
  accuracyMeters: { type: Number, min: 0, max: 10000, default: null },
  rssi: { type: Number, min: -127, max: 0, required: true },
  seenAt: { type: Date, default: Date.now, index: true },
  expiresAt: { type: Date, required: true, default: () => new Date(Date.now() + 7 * 86400000) }
}, { versionKey: false });
schema.index({ expiresAt: 1 }, { expireAfterSeconds: 0 });
schema.index({ deviceId: 1, seenAt: -1 });
schema.index({ beaconToken: 1, seenAt: -1 });
export default mongoose.model("RelaySighting", schema);