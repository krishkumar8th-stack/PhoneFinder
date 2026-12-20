import mongoose from "mongoose";

const locationSchema = new mongoose.Schema({
  ownerId: { type: mongoose.Schema.Types.ObjectId, ref: "User", required: true, index: true },
  deviceId: { type: mongoose.Schema.Types.ObjectId, ref: "Device", required: true, index: true },
  latitude: { type: Number, required: true, min: -90, max: 90 },
  longitude: { type: Number, required: true, min: -180, max: 180 },
  recordedAt: { type: Date, default: Date.now, index: true },
  source: { type: String, enum: ["lost_mode", "manual"], default: "manual" }
}, { versionKey: false });
locationSchema.index({ ownerId: 1, recordedAt: -1 });
export default mongoose.model("Location", locationSchema);
