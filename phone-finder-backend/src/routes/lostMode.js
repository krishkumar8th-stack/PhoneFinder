import { Router } from "express";
import LostMode from "../models/LostMode.js";
import Device from "../models/Device.js";
import { requireAuth } from "../middleware/auth.js";

const router = Router();
router.use(requireAuth);

router.get("/:deviceId", async (req, res, next) => {
  try {
    const device = await Device.findOne({ _id: req.params.deviceId, ownerId: req.user._id });
    if (!device) return res.status(404).json({ message: "Registered device not found." });
    const status = await LostMode.findOne({ ownerId: req.user._id, deviceId: device._id }).lean();
    res.json({ isActive: Boolean(status?.isActive), updatedAt: status?.updatedAt || null });
  } catch (error) { next(error); }
});

router.put("/:deviceId", async (req, res, next) => {
  try {
    if (typeof req.body.isActive !== "boolean") return res.status(400).json({ message: "isActive must be true or false." });
    const device = await Device.findOne({ _id: req.params.deviceId, ownerId: req.user._id });
    if (!device) return res.status(404).json({ message: "Registered device not found." });
    const status = await LostMode.findOneAndUpdate(
      { ownerId: req.user._id, deviceId: device._id },
      { $set: { isActive: req.body.isActive, updatedAt: new Date() }, $setOnInsert: { ownerId: req.user._id, deviceId: device._id } },
      { new: true, upsert: true, runValidators: true }
    ).lean();
    res.json({ isActive: status.isActive, updatedAt: status.updatedAt });
  } catch (error) { next(error); }
});

export default router;
