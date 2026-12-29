import { Router } from "express";
import bcrypt from "bcryptjs";
import jwt from "jsonwebtoken";
import User from "../models/User.js";
import Device from "../models/Device.js";
import Location from "../models/Location.js";
import LostMode from "../models/LostMode.js";
import RelayPreference from "../models/RelayPreference.js";
import RelaySighting from "../models/RelaySighting.js";
import { requireAuth } from "../middleware/auth.js";

const router = Router();
const normalizeEmail = value => String(value || "").trim().toLowerCase();
const validEmail = value => /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value);
const passwordOkay = value => typeof value === "string" && value.length >= 8 && value.length <= 72;

function issueToken(user) {
  return jwt.sign({ sub: user._id.toString() }, process.env.JWT_SECRET, {
    expiresIn: process.env.JWT_EXPIRES_IN || "7d"
  });
}

// Email OTP has been removed. Accounts are created directly with email + password.
// Since ownership is not verified here, emailVerified remains false.
router.post("/signup", async (req, res, next) => {
  try {
    const name = String(req.body.name || "").trim().slice(0, 60);
    const email = normalizeEmail(req.body.email);
    const { password, securityCode } = req.body;

    if (!name) return res.status(400).json({ message: "Enter your name." });
    if (!validEmail(email)) return res.status(400).json({ message: "Enter a valid email address." });
    if (!passwordOkay(password)) return res.status(400).json({ message: "Password must contain 8–72 characters." });
    if (typeof securityCode !== "string" || !/^[A-Za-z0-9]{6,12}$/.test(securityCode)) return res.status(400).json({ message: "Security code must contain 6–12 letters or numbers." });
    if (await User.exists({ email })) {
      return res.status(409).json({ message: "An account already exists for this email. Please sign in." });
    }

    const passwordHash = await bcrypt.hash(password, 12);
    const securityCodeHash = await bcrypt.hash(securityCode, 12);
    const user = await User.create({ name, email, passwordHash, securityCodeHash, emailVerified: false });
    res.status(201).json({
      message: "Account created successfully.",
      token: issueToken(user),
      user: { id: user._id, name: user.name, email: user.email }
    });
  } catch (error) {
    if (error?.code === 11000) return res.status(409).json({ message: "An account already exists for this email. Please sign in." });
    next(error);
  }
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

router.get("/me", requireAuth, (req, res) => {
  res.json({ user: { id: req.user._id, name: req.user.name, email: req.user.email } });
});


router.put("/password", requireAuth, async (req, res, next) => {
  try {
    const { currentPassword, newPassword } = req.body;
    if (!passwordOkay(newPassword)) return res.status(400).json({ message: "New password must contain 8–72 characters." });
    const user = await User.findById(req.user._id).select("+passwordHash");
    if (!user || !(await bcrypt.compare(String(currentPassword || ""), user.passwordHash))) {
      return res.status(401).json({ message: "Current password is incorrect." });
    }
    user.passwordHash = await bcrypt.hash(newPassword, 12);
    await user.save();
    res.json({ message: "Password updated successfully. Sign in again on other devices if needed." });
  } catch (error) { next(error); }
});

router.delete("/account", requireAuth, async (req, res, next) => {
  try {
    const { password } = req.body;
    const user = await User.findById(req.user._id).select("+passwordHash");
    if (!user || !(await bcrypt.compare(String(password || ""), user.passwordHash))) {
      return res.status(401).json({ message: "Password confirmation failed." });
    }
    const ownedDevices = await Device.find({ ownerId: user._id }).select("+beaconToken").lean();
    const beaconTokens = ownedDevices.map(device => device.beaconToken).filter(Boolean);
    await Promise.all([
      Device.deleteMany({ ownerId: user._id }),
      Location.deleteMany({ ownerId: user._id }),
      LostMode.deleteMany({ ownerId: user._id }),
      RelayPreference.deleteOne({ userId: user._id }),
      RelaySighting.deleteMany({ relayUserId: user._id }),
      RelaySighting.deleteMany({ beaconToken: { $in: beaconTokens } })
    ]);
    await User.deleteOne({ _id: user._id });
    res.json({ message: "Account and associated cloud data deleted." });
  } catch (error) { next(error); }
});

export default router;
