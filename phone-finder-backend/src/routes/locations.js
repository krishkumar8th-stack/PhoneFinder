import { Router } from "express";
import Location from "../models/Location.js";
import Device from "../models/Device.js";
import { requireAuth } from "../middleware/auth.js";

const router = Router();
router.use(requireAuth);

router.get("/", async (req, res, next) => {
  try {
    const limit = Math.min(Math.max(Number(req.query.limit) || 100, 1), 500);
    const filter = { ownerId: req.user._id };
    if (req.query.deviceId) {
      const device = await Device.findOne({ _id: req.query.deviceId, ownerId: req.user._id }).select("_id");
      if (!device) return res.status(404).json({ message: "Registered device not found." });
      filter.deviceId = device._id;
    }
    const locations = await Location.find(filter)
      .sort({ recordedAt: -1 }).limit(limit).lean();
    res.json({ locations });
  } catch (error) { next(error); }
});

router.post("/", async (req, res, next) => {
  try {
    const { deviceId, latitude, longitude } = req.body;
    if (!deviceId || !Number.isFinite(latitude) || !Number.isFinite(longitude) ||
        latitude < -90 || latitude > 90 || longitude < -180 || longitude > 180) {
      return res.status(400).json({ message: "Valid device and GPS coordinates are required." });
    }
    const device = await Device.findOne({ _id: deviceId, ownerId: req.user._id });
    if (!device) return res.status(404).json({ message: "Registered device not found." });
    const location = await Location.create({
      ownerId: req.user._id, deviceId: device._id, latitude, longitude,
      source: req.body.source === "lost_mode" ? "lost_mode" : "manual",
      recordedAt: req.body.recordedAt ? new Date(req.body.recordedAt) : new Date()
    });
    await Device.updateOne({ _id: device._id, ownerId: req.user._id }, { $set: { lastSeen: new Date() } });
    res.status(201).json({ location });
  } catch (error) { next(error); }
});

router.delete("/", async (req, res, next) => {
  try {
    const result = await Location.deleteMany({ ownerId: req.user._id });
    res.json({ message: "Cloud location history cleared.", deletedCount: result.deletedCount });
  } catch (error) { next(error); }
});

export default router;
