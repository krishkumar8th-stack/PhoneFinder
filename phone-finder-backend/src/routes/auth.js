import { Router } from "express";
import bcrypt from "bcryptjs";
import jwt from "jsonwebtoken";
import User from "../models/User.js";
import EmailOtp from "../models/EmailOtp.js";
import { generateOtp, hashOtp, verifyOtp } from "../utils/otp.js";
import { sendOtpEmail } from "../services/email.js";
import { requireAuth } from "../middleware/auth.js";

const router = Router();
const ttlMinutes = Number(process.env.OTP_TTL_MINUTES || 5);
const resendSeconds = Number(process.env.OTP_RESEND_SECONDS || 60);
const normalizeEmail = value => String(value || "").trim().toLowerCase();
const validEmail = value => /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value);
const passwordOkay = value => typeof value === "string" && value.length >= 8 && value.length <= 72;

function issueToken(user) {
  return jwt.sign({ sub: user._id.toString() }, process.env.JWT_SECRET, {
    expiresIn: process.env.JWT_EXPIRES_IN || "7d"
  });
}

async function createAndSendOtp(email, purpose) {
  const existing = await EmailOtp.findOne({ email, purpose, consumedAt: null }).sort({ createdAt: -1 });
  if (existing && Date.now() - existing.lastSentAt.getTime() < resendSeconds * 1000) {
    const error = new Error("Please wait before requesting another code.");
    error.status = 429;
    throw error;
  }

  const code = generateOtp();
  await EmailOtp.deleteMany({ email, purpose });
  const challenge = await EmailOtp.create({
    email, purpose, codeHash: hashOtp(code),
    expiresAt: new Date(Date.now() + ttlMinutes * 60 * 1000),
    lastSentAt: new Date()
  });

  try {
    await sendOtpEmail(email, code, purpose);
  } catch (error) {
    // Do not leave an unusable OTP or block the user behind the resend cooldown.
    await EmailOtp.deleteOne({ _id: challenge._id });
    throw error;
  }
}

router.post("/signup/request-otp", async (req, res, next) => {
  try {
    const email = normalizeEmail(req.body.email);
    if (!validEmail(email)) return res.status(400).json({ message: "Enter a valid email address." });
    if (await User.exists({ email })) {
      return res.status(409).json({ message: "An account already exists for this email. Please sign in or use Forgot password." });
    }
    await createAndSendOtp(email, "signup");
    res.json({ message: "If this address can be registered, a verification code will be sent." });
  } catch (error) { next(error); }
});

router.post("/signup/verify-otp", async (req, res, next) => {
  try {
    const email = normalizeEmail(req.body.email);
    const { code, name, password } = req.body;
    if (!validEmail(email) || !/^\d{6}$/.test(String(code || "")) || !passwordOkay(password)) {
      return res.status(400).json({ message: "Check your email, 6-digit code and password (8–72 characters)." });
    }
    if (await User.exists({ email })) return res.status(409).json({ message: "An account already exists. Please log in." });

    const challenge = await EmailOtp.findOne({ email, purpose: "signup", consumedAt: null }).sort({ createdAt: -1 });
    if (!challenge || challenge.expiresAt <= new Date()) return res.status(400).json({ message: "Code expired. Request a new one." });
    if (challenge.attempts >= 5) return res.status(429).json({ message: "Too many incorrect attempts. Request a new code." });
    if (!verifyOtp(code, challenge.codeHash)) {
      challenge.attempts += 1;
      await challenge.save();
      return res.status(400).json({ message: "Incorrect verification code." });
    }

    const passwordHash = await bcrypt.hash(password, 12);
    const user = await User.create({ name: String(name || "").trim().slice(0, 60), email, passwordHash, emailVerified: true });
    challenge.consumedAt = new Date();
    await challenge.save();
    res.status(201).json({ message: "Account created.", token: issueToken(user), user: { id: user._id, name: user.name, email: user.email } });
  } catch (error) { next(error); }
});

router.post("/login", async (req, res, next) => {
  try {
    const email = normalizeEmail(req.body.email);
    const { password } = req.body;
    if (!validEmail(email) || typeof password !== "string") return res.status(400).json({ message: "Enter your email and password." });
    const user = await User.findOne({ email }).select("+passwordHash");
    if (!user || !(await bcrypt.compare(password, user.passwordHash))) {
      return res.status(401).json({ message: "Email or password is incorrect." });
    }
    res.json({ message: "Login successful.", token: issueToken(user), user: { id: user._id, name: user.name, email: user.email } });
  } catch (error) { next(error); }
});

router.post("/password/request-otp", async (req, res, next) => {
  try {
    const email = normalizeEmail(req.body.email);
    if (!validEmail(email)) return res.status(400).json({ message: "Enter a valid email address." });
    if (await User.exists({ email })) await createAndSendOtp(email, "password_reset");
    res.json({ message: "If an account exists for this address, a reset code will be sent." });
  } catch (error) { next(error); }
});

router.post("/password/reset", async (req, res, next) => {
  try {
    const email = normalizeEmail(req.body.email);
    const { code, newPassword } = req.body;
    if (!validEmail(email) || !/^\d{6}$/.test(String(code || "")) || !passwordOkay(newPassword)) {
      return res.status(400).json({ message: "Check your email, 6-digit code and new password (8–72 characters)." });
    }
    const challenge = await EmailOtp.findOne({ email, purpose: "password_reset", consumedAt: null }).sort({ createdAt: -1 });
    if (!challenge || challenge.expiresAt <= new Date()) return res.status(400).json({ message: "Code expired or invalid. Request a new one." });
    if (challenge.attempts >= 5) return res.status(429).json({ message: "Too many incorrect attempts. Request a new code." });
    if (!verifyOtp(code, challenge.codeHash)) {
      challenge.attempts += 1;
      await challenge.save();
      return res.status(400).json({ message: "Incorrect verification code." });
    }
    const passwordHash = await bcrypt.hash(newPassword, 12);
    const user = await User.findOneAndUpdate({ email }, { passwordHash }, { new: true });
    challenge.consumedAt = new Date();
    await challenge.save();
    if (!user) return res.status(400).json({ message: "Unable to reset password for this account." });
    res.json({ message: "Password updated. Please log in again." });
  } catch (error) { next(error); }
});

router.get("/me", requireAuth, (req, res) => {
  res.json({ user: { id: req.user._id, name: req.user.name, email: req.user.email } });
});

export default router;
