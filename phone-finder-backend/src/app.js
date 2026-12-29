import express from "express";
import cors from "cors";
import helmet from "helmet";
import rateLimit from "express-rate-limit";
import authRoutes from "./routes/auth.js";
import deviceRoutes from "./routes/devices.js";
import locationRoutes from "./routes/locations.js";
import lostModeRoutes from "./routes/lostMode.js";
import relayRoutes from "./routes/relay.js";
import lostPhoneStatusRoutes from "./routes/lostPhoneStatus.js";

const app = express();
// Render runs behind one trusted reverse proxy. This lets express-rate-limit
// read the client IP from Render's forwarded headers correctly.
app.set("trust proxy", 1);
app.disable("x-powered-by");
app.use(helmet());
app.use(cors({
  origin: process.env.CLIENT_ORIGIN === "*" ? true : (process.env.CLIENT_ORIGIN || "").split(",").filter(Boolean),
  credentials: false
}));
app.use(express.json({ limit: "20kb" }));

app.get("/health", (_req, res) => res.json({ status: "ok", service: "phone-finder-api" }));
const authLimiter = rateLimit({
  windowMs: 15 * 60 * 1000,
  limit: 30,
  standardHeaders: "draft-7",
  legacyHeaders: false,
  message: { message: "Too many authentication attempts. Please try again later." }
});
const cloudApiLimiter = rateLimit({
  windowMs: 15 * 60 * 1000,
  limit: 180,
  standardHeaders: "draft-7",
  legacyHeaders: false,
  message: { message: "Cloud sync is temporarily rate limited. Please try again shortly." }
});
app.use("/api/auth", authLimiter, authRoutes);
app.use("/api/devices", cloudApiLimiter, deviceRoutes);
app.use("/api/locations", cloudApiLimiter, locationRoutes);
app.use("/api/lost-mode", cloudApiLimiter, lostModeRoutes);
app.use("/api/relay", rateLimit({ windowMs: 15 * 60 * 1000, limit: 90, standardHeaders: "draft-7", legacyHeaders: false }), relayRoutes);
app.use("/api/lost-phone-status", cloudApiLimiter, lostPhoneStatusRoutes);

app.use((req, res) => res.status(404).json({ message: "Route not found." }));
app.use((error, _req, res, _next) => {
  console.error("API error:", error.message);
  const status = error.status || (error.code === 11000 ? 409 : 500);
  res.status(status).json({
    message: status >= 500 ? "Something went wrong. Please try again." : error.message
  });
});

export default app;
