import { Router } from "express";
import bcrypt from "bcryptjs";
import Device from "../models/Device.js";
import LostMode from "../models/LostMode.js";
import Location from "../models/Location.js";
import RelaySighting from "../models/RelaySighting.js";
import { requireAuth } from "../middleware/auth.js";

const router = Router();

router.get("/my", requireAuth, async (req, res, next) => {
  try {
    const devices = await Device.find({ ownerId: req.user._id })
      .sort({ lastSeen: -1 })
      .select("deviceName manufacturer model seriesId lastSeen securityCodeHash")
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
        seriesId: device.seriesId,
        lastSeen: device.lastSeen,
        securityCodeSet: Boolean(device.securityCodeHash),
        lostModeActive: Boolean(lostMode?.isActive),
        latestDirectLocation,
        latestRelaySighting,
        directLocationCount: directCount,
        relaySightingCount: relayCount
      };
    }));
    res.json({ devices: statusDevices });
  } catch (error) { next(error); }
});

router.put("/:deviceId/security-code", requireAuth, async (req, res, next) => {
  try {
    const securityCode = req.body.securityCode;
    if (typeof securityCode !== "string" || !/^[A-Za-z0-9]{6,12}$/.test(securityCode)) {
      return res.status(400).json({ message: "Security code must be 6–12 letters or numbers." });
    }
    const device = await Device.findOne({ _id: req.params.deviceId, ownerId: req.user._id });
    if (!device) return res.status(404).json({ message: "Registered phone not found." });
    device.securityCodeHash = await bcrypt.hash(securityCode, 12);
    await device.save();
    res.json({ message: "Lost Phone Status security code saved.", securityCodeSet: true });
  } catch (error) { next(error); }
});

router.post("/verify", async (req, res, next) => {
  try {
    const seriesId = String(req.body.seriesId || "").trim().toUpperCase();
    const securityCode = req.body.securityCode;
    if (!/^PFS-[A-F0-9]{4}-[A-F0-9]{4}-[A-F0-9]{4}$/.test(seriesId) ||
        typeof securityCode !== "string" || securityCode.length < 6 || securityCode.length > 12) {
      return res.status(400).json({ message: "Enter a valid Series ID and security code." });
    }
    const device = await Device.findOne({ seriesId }).select("+securityCodeHash");
    if (!device || !device.securityCodeHash ||
        !(await bcrypt.compare(securityCode, device.securityCodeHash))) {
      return res.status(401).json({ message: "Series ID or security code is incorrect." });
    }
    const [lostMode, locations, sightings] = await Promise.all([
      LostMode.findOne({ deviceId: device._id, ownerId: device.ownerId }).lean(),
      Location.find({ deviceId: device._id, ownerId: device.ownerId, source: "lost_mode" })
        .sort({ recordedAt: -1 }).limit(200)
        .select("latitude longitude recordedAt source -_id").lean(),
      RelaySighting.find({ deviceId: device._id })
        .sort({ seenAt: -1 }).limit(200)
        .select("latitude longitude accuracyMeters rssi seenAt -_id").lean()
    ]);
    res.json({
      device: { deviceName: device.deviceName, seriesId: device.seriesId },
      lostModeActive: Boolean(lostMode?.isActive),
      locations,
      sightings,
      latestDirectLocation: locations[0] || null,
      latestRelaySighting: sightings[0] || null
    });
  } catch (error) { next(error); }
});

export default router;
