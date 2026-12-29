import mongoose from "mongoose";
import { randomBytes } from "node:crypto";

const deviceSchema = new mongoose.Schema({
  ownerId: { type: mongoose.Schema.Types.ObjectId, ref: "User", required: true, index: true },
  deviceKey: { type: String, required: true, maxlength: 128 },
  deviceName: { type: String, required: true, trim: true, maxlength: 80 },
  manufacturer: { type: String, trim: true, maxlength: 80, default: "" },
  model: { type: String, trim: true, maxlength: 80, default: "" },
  platform: { type: String, enum: ["android"], default: "android" },
  // Owner-facing recovery identifier; generated once per registered phone.
  seriesId: { type: String, unique: true, sparse: true, index: true, match: /^PFS-[A-F0-9]{4}-[A-F0-9]{4}-[A-F0-9]{4}$/ },
  securityCodeHash: { type: String, select: false, default: null },
  // Random opaque BLE identifier. It is not a user ID or phone number.
  beaconToken: { type: String, default: null, select: false, minlength: 24, maxlength: 24, match: /^[a-f0-9]{24}$/ },
  lastSeen: { type: Date, default: Date.now },
  createdAt: { type: Date, default: Date.now }
}, { versionKey: false });
deviceSchema.index({ ownerId: 1, deviceKey: 1 }, { unique: true });
deviceSchema.pre("validate", function(next) {
  if (!this.seriesId) {
    const bytes = randomBytes(6).toString("hex").toUpperCase();
    this.seriesId = `PFS-${bytes.slice(0, 4)}-${bytes.slice(4, 8)}-${bytes.slice(8, 12)}`;
  }
  next();
});
deviceSchema.index({ beaconToken: 1 }, { unique: true, partialFilterExpression: { beaconToken: { $type: "string" } } });
export default mongoose.model("Device", deviceSchema);
