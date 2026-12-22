import { Router } from "express";
import Device from "../models/Device.js";
import RelaySighting from "../models/RelaySighting.js";
import Location from "../models/Location.js";
import LostMode from "../models/LostMode.js";
import { requireAuth } from "../middleware/auth.js";

const router = Router();
router.use(requireAuth);

router.get("/", async (req, res, next) => {
  try {
    const devices = await Device.find({ ownerId: req.user._id }).sort({ lastSeen: -1 }).lean();
    res.json({ devices });
  } catch (error) { next(error); }
});

router.post("/register", async (req, res, next) => {
  try {
    const deviceKey = String(req.body.deviceKey || "").trim();
    const deviceName = String(req.body.deviceName || "").trim().slice(0, 80);
    if (!/^[A-Za-z0-9._:-]{8,128}$/.test(deviceKey) || !deviceName) {
      return res.status(400).json({ message: "A valid device identifier and name are required." });
    }
    const device = await Device.findOneAndUpdate(
      { ownerId: req.user._id, deviceKey },
      { $set: {
        deviceName,
        manufacturer: String(req.body.manufacturer || "").trim().slice(0, 80),
        model: String(req.body.model || "").trim().slice(0, 80),
        lastSeen: new Date()
      }, $setOnInsert: { ownerId: req.user._id, deviceKey, platform: "android", createdAt: new Date() } },
      { new: true, upsert: true, runValidators: true }
    );
    res.status(200).json({ device });
  } catch (error) { next(error); }
});

router.get("/:id/recovery", async (req, res, next) => {
  try {
    const device = await Device.findOne({ _id: req.params.id, ownerId: req.user._id }).lean();
    if (!device) return res.status(404).json({ message: "Registered device not found." });
    const [lostMode, locations] = await Promise.all([
      LostMode.findOne({ ownerId: req.user._id, deviceId: device._id }).lean(),
      Location.find({ ownerId: req.user._id, deviceId: device._id })
        .sort({ recordedAt: -1 }).limit(100).lean()
    ]);
    res.json({
      device,
      lostMode: { isActive: Boolean(lostMode?.isActive), updatedAt: lostMode?.updatedAt || null },
      locations
    });
  } catch (error) { next(error); }
});

router.patch("/:id/status", async (req, res, next) => {
  try {
    const { bluetoothEnabled, locationEnabled, internetConnected, batteryLevel, recoveryReady, lostModeActive } = req.body;
    const booleanFields = [bluetoothEnabled, locationEnabled, internetConnected, recoveryReady, lostModeActive];
    if (booleanFields.some(value => value !== undefined && typeof value !== "boolean") ||
        (batteryLevel !== undefined && (!Number.isInteger(batteryLevel) || batteryLevel < 0 || batteryLevel > 100))) {
      return res.status(400).json({ message: "Invalid device status payload." });
    }
    const update = { lastSeen: new Date(), statusUpdatedAt: new Date() };
    if (bluetoothEnabled !== undefined) update.bluetoothEnabled = bluetoothEnabled;
    if (locationEnabled !== undefined) update.locationEnabled = locationEnabled;
    if (internetConnected !== undefined) update.internetConnected = internetConnected;
    if (batteryLevel !== undefined) update.batteryLevel = batteryLevel;
    if (recoveryReady !== undefined) update.recoveryReady = recoveryReady;
    if (lostModeActive !== undefined) update.lostModeActive = lostModeActive;
    const device = await Device.findOneAndUpdate(
      { _id: req.params.id, ownerId: req.user._id },
      { $set: update },
      { new: true, runValidators: true }
    ).select("-beaconToken").lean();
    if (!device) return res.status(404).json({ message: "Registered device not found." });
    res.json({ device });
  } catch (error) { next(error); }
});

router.delete("/:id", async (req, res, next) => {
  try {
    const device = await Device.findOneAndDelete({ _id: req.params.id, ownerId: req.user._id }).select("+beaconToken");
    if (!device) return res.status(404).json({ message: "Device not found." });
    const Location = (await import("../models/Location.js")).default;
    const LostMode = (await import("../models/LostMode.js")).default;
    await Promise.all([
      Location.deleteMany({ ownerId: req.user._id, deviceId: device._id }),
      LostMode.deleteMany({ ownerId: req.user._id, deviceId: device._id }),
      RelaySighting.deleteMany({ beaconToken: device.beaconToken })
    ]);
    res.json({ message: "Device and its cloud records deleted." });
  } catch (error) { next(error); }
});

export default router;
