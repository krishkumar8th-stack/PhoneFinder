import "dotenv/config";
import app from "./app.js";
import { connectDatabase } from "./config/database.js";

const port = Number(process.env.PORT || 5000);
for (const key of ["JWT_SECRET", "OTP_PEPPER", "RESEND_API_KEY"]) {
  if (!process.env[key] || process.env[key].length < (key === "RESEND_API_KEY" ? 8 : 32)) {
    throw new Error(`${key} must be configured in .env (secrets must be at least 32 characters).`);
  }
}
if (!process.env.RESEND_FROM) {
  throw new Error("RESEND_FROM must be configured in .env.");
}

try {
  await connectDatabase();
  app.listen(port, "0.0.0.0", () => console.log(`Phone Finder API listening on port ${port}`));
} catch (error) {
  console.error("Server startup failed:", error.message);
  process.exit(1);
}
