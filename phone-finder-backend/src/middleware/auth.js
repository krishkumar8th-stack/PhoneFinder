import jwt from "jsonwebtoken";
import User from "../models/User.js";

export function isSessionVersionCurrent(tokenVersion, userTokenVersion) {
  const presentedVersion = tokenVersion ?? 0;
  return Number.isInteger(presentedVersion) && presentedVersion === (userTokenVersion ?? 0);
}

export async function requireAuth(req, res, next) {
  const header = req.headers.authorization || "";
  const token = header.startsWith("Bearer ") ? header.slice(7) : null;
  if (!token) return res.status(401).json({ message: "Authentication required." });

  try {
    const payload = jwt.verify(token, process.env.JWT_SECRET);
    const user = await User.findById(payload.sub).select("_id name email tokenVersion");
    if (!user) return res.status(401).json({ message: "Session is no longer valid." });
    if (!isSessionVersionCurrent(payload.tokenVersion, user.tokenVersion)) {
      return res.status(401).json({ message: "Session has been revoked. Please sign in again." });
    }
    req.user = user;
    return next();
  } catch (error) {
    // Invalid/expired tokens are authentication failures. Database and
    // configuration failures must reach the central error handler as 5xx.
    if (
      error instanceof jwt.JsonWebTokenError ||
      error instanceof jwt.TokenExpiredError ||
      error instanceof jwt.NotBeforeError
    ) {
      return res.status(401).json({ message: "Invalid or expired session." });
    }
    return next(error);
  }
}
