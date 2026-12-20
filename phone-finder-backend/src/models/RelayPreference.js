import mongoose from "mongoose";
const schema = new mongoose.Schema({
  userId: { type: mongoose.Schema.Types.ObjectId, ref: "User", required: true, unique: true },
  enabled: { type: Boolean, default: false },
  updatedAt: { type: Date, default: Date.now }
}, { versionKey: false });
export default mongoose.model("RelayPreference", schema);