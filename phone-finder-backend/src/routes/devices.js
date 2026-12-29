import { Router } from "express";
import { randomBytes } from "node:crypto";
import Device from "../models/Device.js";
import RelaySighting from "../models/RelaySighting.js";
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
      }, $setOnInsert: { ownerId: req.user._id, deviceKey, platform: "android", seriesId: `PFS-${randomBytes(6).toString("hex").toUpperCase().match(/.{4}/g).join("-")}`, createdAt: new Date() } },
      { new: true, upsert: true, runValidators: true }
    );
    if (!device.seriesId) {
      device.seriesId = `PFS-${randomBytes(6).toString("hex").toUpperCase().match(/.{4}/g).join("-")}`;
      await device.save();
    }
    res.status(200).json({ device: { _id: device._id, deviceName: device.deviceName, seriesId: device.seriesId, lastSeen: device.lastSeen } });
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
