import mongoose from "mongoose";

const deviceSchema = new mongoose.Schema({
  ownerId: { type: mongoose.Schema.Types.ObjectId, ref: "User", required: true, index: true },
  deviceKey: { type: String, required: true, maxlength: 128 },
  deviceName: { type: String, required: true, trim: true, maxlength: 80 },
  manufacturer: { type: String, trim: true, maxlength: 80, default: "" },
  model: { type: String, trim: true, maxlength: 80, default: "" },
  platform: { type: String, enum: ["android"], default: "android" },
  lastSeen: { type: Date, default: Date.now },
  createdAt: { type: Date, default: Date.now }
}, { versionKey: false });
deviceSchema.index({ ownerId: 1, deviceKey: 1 }, { unique: true });
export default mongoose.model("Device", deviceSchema);
