import { Router } from "express";
import bcrypt from "bcryptjs";
import User from "../models/User.js";
import Device from "../models/Device.js";
import LostMode from "../models/LostMode.js";
import Location from "../models/Location.js";
import RelaySighting from "../models/RelaySighting.js";
import { requireAuth } from "../middleware/auth.js";

const router = Router();

router.get("/my", requireAuth, async (req, res, next) => {
  try {
    const account = await User.findById(req.user._id).select("+securityCodeHash").lean();
    const devices = await Device.find({ ownerId: req.user._id })
      .sort({ lastSeen: -1 })
      .select("deviceName manufacturer model lastSeen")
      .lean();
    const statusDevices = await Promise.all(devices.map(async device => {
      const [lostMode, latestDirectLocation, latestRelaySighting, directCount, relayCount] = await Promise.all([
        LostMode.findOne({ deviceId: device._id, ownerId: req.user._id }).select("isActive").lean(),
        Location.findOne({ deviceId: device._id, ownerId: req.user._id, source: "lost_mode" })
          .sort({ recordedAt: -1 }).select("latitude longitude recordedAt").lean(),
        RelaySighting.findOne({ deviceId: device._id })
          .sort({ seenAt: -1 }).select("latitude longitude accuracyMeters rssi seenAt").lean(),
        Location.countDocuments({ deviceId: device._id, ownerId: req.user._id, source: "lost_mode" }),
        RelaySighting.countDocuments({ deviceId: device._id })
      ]);
      return {
        deviceId: device._id,
        deviceName: device.deviceName,
        manufacturer: device.manufacturer,
        model: device.model,
        lastSeen: device.lastSeen,
        lostModeActive: Boolean(lostMode?.isActive),
        latestDirectLocation,
        latestRelaySighting,
        directLocationCount: directCount,
        relaySightingCount: relayCount
      };
    }));
    res.json({ account: { email: req.user.email, securityCodeSet: Boolean(account?.securityCodeHash) }, devices: statusDevices });
  } catch (error) { next(error); }
});

router.put("/security-code", requireAuth, async (req, res, next) => {
  try {
    const securityCode = req.body.securityCode;
    if (typeof securityCode !== "string" || !/^[A-Za-z0-9]{6,12}$/.test(securityCode)) {
      return res.status(400).json({ message: "Security code must be 6–12 letters or numbers." });
    }
    const user = await User.findById(req.user._id);
    if (!user) return res.status(404).json({ message: "Account not found." });
    user.securityCodeHash = await bcrypt.hash(securityCode, 12);
    await user.save();
    res.json({ message: "Account recovery security code saved.", securityCodeSet: true });
  } catch (error) { next(error); }
});

router.post("/verify", async (req, res, next) => {
  try {
    const email = String(req.body.email || "").trim().toLowerCase();
    const securityCode = req.body.securityCode;
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email) ||
        typeof securityCode !== "string" || securityCode.length < 6 || securityCode.length > 12) {
      return res.status(400).json({ message: "Enter a valid account email and security code." });
    }
    const user = await User.findOne({ email }).select("+securityCodeHash");
    if (!user || !user.securityCodeHash || !(await bcrypt.compare(securityCode, user.securityCodeHash))) {
      return res.status(401).json({ message: "Email or security code is incorrect." });
    }
    const devices = await Device.find({ ownerId: user._id }).select("deviceName manufacturer model lastSeen").lean();
    const statusDevices = await Promise.all(devices.map(async device => {
      const [lostMode, locations, sightings] = await Promise.all([
        LostMode.findOne({ deviceId: device._id, ownerId: user._id }).lean(),
        Location.find({ deviceId: device._id, ownerId: user._id, source: "lost_mode" })
          .sort({ recordedAt: -1 }).limit(200)
          .select("latitude longitude recordedAt source -_id").lean(),
        RelaySighting.find({ deviceId: device._id })
          .sort({ seenAt: -1 }).limit(200)
          .select("latitude longitude accuracyMeters rssi seenAt -_id").lean()
      ]);
      return {
        deviceId: device._id,
        deviceName: device.deviceName,
        lostModeActive: Boolean(lostMode?.isActive),
        locations,
        sightings,
        latestDirectLocation: locations[0] || null,
        latestRelaySighting: sightings[0] || null
      };
    }));
    const locations = statusDevices.flatMap(item => item.locations).sort((a, b) => new Date(a.recordedAt) - new Date(b.recordedAt)).slice(-200);
    const sightings = statusDevices.flatMap(item => item.sightings).sort((a, b) => new Date(a.seenAt) - new Date(b.seenAt)).slice(-200);
    res.json({
      account: { email: user.email },
      deviceCount: statusDevices.length,
      devices: statusDevices,
      device: { deviceName: statusDevices.length === 1 ? statusDevices[0].deviceName : String(statusDevices.length) + " registered phones" },
      lostModeActive: statusDevices.some(item => item.lostModeActive),
      locations,
      sightings
    });
  } catch (error) { next(error); }
});

export default router;
