import mongoose from "mongoose";

const deviceSchema = new mongoose.Schema({
  ownerId: { type: mongoose.Schema.Types.ObjectId, ref: "User", required: true, index: true },
  deviceKey: { type: String, required: true, maxlength: 128 },
  deviceName: { type: String, required: true, trim: true, maxlength: 80 },
  manufacturer: { type: String, trim: true, maxlength: 80, default: "" },
  model: { type: String, trim: true, maxlength: 80, default: "" },
  platform: { type: String, enum: ["android"], default: "android" },
  // Random opaque BLE identifier. It is not a user ID or phone number.
  beaconToken: { type: String, default: null, select: false, minlength: 24, maxlength: 24, match: /^[a-f0-9]{24}$/ },
  bluetoothEnabled: { type: Boolean, default: null },
  locationEnabled: { type: Boolean, default: null },
  internetConnected: { type: Boolean, default: null },
  batteryLevel: { type: Number, min: 0, max: 100, default: null },
  recoveryReady: { type: Boolean, default: false },
  lostModeActive: { type: Boolean, default: false },
  statusUpdatedAt: { type: Date, default: null },
  lastSeen: { type: Date, default: Date.now },
  createdAt: { type: Date, default: Date.now }
}, { versionKey: false });
deviceSchema.index({ ownerId: 1, deviceKey: 1 }, { unique: true });
deviceSchema.index({ beaconToken: 1 }, { unique: true, partialFilterExpression: { beaconToken: { $type: "string" } } });
export default mongoose.model("Device", deviceSchema);
