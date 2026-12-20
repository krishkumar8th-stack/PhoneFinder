import mongoose from "mongoose";

const schema = new mongoose.Schema({
  ownerId: { type: mongoose.Schema.Types.ObjectId, ref: "User", required: true, index: true },
  deviceId: { type: mongoose.Schema.Types.ObjectId, ref: "Device", required: true, index: true },
  status: { type: String, enum: ["pending", "delivered"], default: "pending", index: true },
  createdAt: { type: Date, default: Date.now, expires: 86400 }
}, { versionKey: false });

schema.index({ deviceId: 1, status: 1, createdAt: -1 });
export default mongoose.model("AlarmCommand", schema);
