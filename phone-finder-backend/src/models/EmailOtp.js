import mongoose from "mongoose";

const emailOtpSchema = new mongoose.Schema({
  email: { type: String, required: true, lowercase: true, trim: true, index: true },
  purpose: { type: String, enum: ["signup", "password_reset"], required: true },
  codeHash: { type: String, required: true },
  expiresAt: { type: Date, required: true, index: { expires: 0 } },
  lastSentAt: { type: Date, required: true },
  attempts: { type: Number, default: 0 },
  consumedAt: { type: Date, default: null }
}, { timestamps: true, versionKey: false });

emailOtpSchema.index({ email: 1, purpose: 1 });
export default mongoose.model("EmailOtp", emailOtpSchema);
