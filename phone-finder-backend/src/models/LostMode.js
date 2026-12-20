import mongoose from "mongoose";

const lostModeSchema = new mongoose.Schema({
  ownerId: { type: mongoose.Schema.Types.ObjectId, ref: "User", required: true, index: true },
  deviceId: { type: mongoose.Schema.Types.ObjectId, ref: "Device", required: true },
  isActive: { type: Boolean, default: false },
  updatedAt: { type: Date, default: Date.now }
}, { versionKey: false });
lostModeSchema.index({ ownerId: 1, deviceId: 1 }, { unique: true });
export default mongoose.model("LostMode", lostModeSchema);
