import { randomBytes } from "node:crypto";
import { Router } from "express";
import Device from "../models/Device.js";
import LostMode from "../models/LostMode.js";
import RelayPreference from "../models/RelayPreference.js";
import RelaySighting from "../models/RelaySighting.js";
import AlarmCommand from "../models/AlarmCommand.js";
import { requireAuth } from "../middleware/auth.js";

const router = Router();
router.use(requireAuth);

router.get("/opt-in", async (req, res, next) => {
  try {
    const preference = await RelayPreference.findOne({ userId: req.user._id }).lean();
    res.json({ enabled: Boolean(preference?.enabled), updatedAt: preference?.updatedAt || null });
  } catch (error) { next(error); }
});

router.put("/opt-in", async (req, res, next) => {
  try {
    if (typeof req.body.enabled !== "boolean") return res.status(400).json({ message: "enabled must be true or false." });
    const preference = await RelayPreference.findOneAndUpdate(
      { userId: req.user._id },
      { $set: { enabled: req.body.enabled, updatedAt: new Date() } },
      { new: true, upsert: true, runValidators: true }
    ).lean();
    if (!req.body.enabled) {
      await RelaySighting.deleteMany({ relayUserId: req.user._id });
    }
    res.json({ enabled: preference.enabled, updatedAt: preference.updatedAt });
  } catch (error) { next(error); }
});

router.get("/beacons", async (req, res, next) => {
  try {
    // Only return tokens belonging to this authenticated owner and active Lost Mode devices.
    const activeModes = await LostMode.find({ ownerId: req.user._id, isActive: true })
      .select("deviceId").lean();
    const deviceIds = activeModes.map(mode => mode.deviceId);
    if (!deviceIds.length) return res.json({ beacons: [] });
    const devices = await Device.find({
      ownerId: req.user._id,
      _id: { $in: deviceIds },
      beaconToken: { $type: "string" }
    }).select("+beaconToken deviceName").lean();
    res.json({
      beacons: devices.map(device => ({
        deviceId: String(device._id),
        deviceName: device.deviceName,
        beaconToken: device.beaconToken
      }))
    });
  } catch (error) { next(error); }
});

router.post("/beacons/:deviceId", async (req, res, next) => {
  try {
    const device = await Device.findOne({ _id: req.params.deviceId, ownerId: req.user._id }).select("+beaconToken");
    if (!device) return res.status(404).json({ message: "Registered device not found." });
    // Rotate the opaque beacon token on every Lost Mode start/session.
    const previousToken = device.beaconToken;
    device.beaconToken = randomBytes(12).toString("hex");
    await device.save();
    if (previousToken) await RelaySighting.deleteMany({ beaconToken: previousToken });
    res.json({ beaconToken: device.beaconToken });
  } catch (error) { next(error); }
});

router.post("/sightings", async (req, res, next) => {
  try {
    const { beaconToken, latitude, longitude, rssi, accuracyMeters, seenAt } = req.body;
    if (typeof beaconToken !== "string" || !/^[a-f0-9]{24}$/.test(beaconToken) ||
        !Number.isFinite(latitude) || latitude < -90 || latitude > 90 ||
        !Number.isFinite(longitude) || longitude < -180 || longitude > 180 ||
        !Number.isInteger(rssi) || rssi < -127 || rssi > 0 ||
        (accuracyMeters !== undefined && (!Number.isFinite(accuracyMeters) || accuracyMeters < 0 || accuracyMeters > 10000))) {
      return res.status(400).json({ message: "Invalid relay sighting payload." });
    }
    const preference = await RelayPreference.findOne({ userId: req.user._id, enabled: true }).lean();
    if (!preference) return res.status(403).json({ message: "Enable Community Relay before sharing sightings." });
    const device = await Device.findOne({ beaconToken }).select("_id ownerId");
    if (!device) return res.status(404).json({ message: "Unknown beacon." });
    const lostMode = await LostMode.findOne({ ownerId: device.ownerId, deviceId: device._id, isActive: true }).lean();
    if (!lostMode) return res.status(409).json({ message: "This device is not currently in Lost Mode." });
    const timestamp = seenAt ? new Date(seenAt) : new Date();
    const now = Date.now();
    if (!Number.isFinite(timestamp.getTime()) || timestamp.getTime() > now + 300000 || timestamp.getTime() < now - 86400000) {
      return res.status(400).json({ message: "Sighting timestamp is outside the accepted window." });
    }
    const duplicate = await RelaySighting.findOne({
      beaconToken, relayUserId: req.user._id, seenAt: { $gte: new Date(now - 60000) }
    }).lean();
    if (duplicate) return res.status(200).json({ accepted: true, duplicate: true });
    await RelaySighting.create({
      beaconToken, relayUserId: req.user._id, latitude, longitude, rssi,
      accuracyMeters: accuracyMeters ?? null, seenAt: timestamp
    });
    res.status(201).json({ accepted: true });
  } catch (error) { next(error); }
});

router.get("/sightings/:deviceId", async (req, res, next) => {
  try {
    const device = await Device.findOne({ _id: req.params.deviceId, ownerId: req.user._id }).select("+beaconToken");
    if (!device) return res.status(404).json({ message: "Registered device not found." });
    if (!device.beaconToken) return res.json({ sightings: [] });
    const lostMode = await LostMode.findOne({ ownerId: req.user._id, deviceId: device._id, isActive: true }).lean();
    if (!lostMode) return res.json({ sightings: [] });
    const sightings = await RelaySighting.find({ beaconToken: device.beaconToken })
      .sort({ seenAt: -1 }).limit(100)
      .select("latitude longitude accuracyMeters rssi seenAt -_id").lean();
    res.json({ sightings });
  } catch (error) { next(error); }
});

/**
 * Queue a one-shot audible alert for an owner's own registered device.
 * The target app polls while Lost Mode is active and acknowledges delivery.
 */
router.post("/alarm/:deviceId", async (req, res, next) => {
  try {
    const device = await Device.findOne({ _id: req.params.deviceId, ownerId: req.user._id }).select("_id");
    if (!device) return res.status(404).json({ message: "Registered device not found." });
    const lostMode = await LostMode.findOne({ ownerId: req.user._id, deviceId: device._id, isActive: true }).lean();
    if (!lostMode) return res.status(409).json({ message: "Turn on Lost Mode before sending an alarm." });
    const pending = await AlarmCommand.countDocuments({ ownerId: req.user._id, deviceId: device._id, status: "pending" });
    if (pending >= 3) return res.status(429).json({ message: "An alarm request is already queued." });
    const command = await AlarmCommand.create({ ownerId: req.user._id, deviceId: device._id });
    res.status(202).json({ queued: true, commandId: command._id, createdAt: command.createdAt });
  } catch (error) { next(error); }
});

router.get("/alarm/:deviceId/pending", async (req, res, next) => {
  try {
    const device = await Device.findOne({ _id: req.params.deviceId, ownerId: req.user._id }).select("_id");
    if (!device) return res.status(404).json({ message: "Registered device not found." });
    const lostMode = await LostMode.findOne({ ownerId: req.user._id, deviceId: device._id, isActive: true }).lean();
    if (!lostMode) return res.json({ command: null });
    const command = await AlarmCommand.findOneAndUpdate(
      { ownerId: req.user._id, deviceId: device._id, status: "pending" },
      { $set: { status: "delivered" } },
      { new: false, sort: { createdAt: 1 } }
    ).lean();
    res.json({ command: command ? { id: command._id, createdAt: command.createdAt } : null });
  } catch (error) { next(error); }
});

export default router;