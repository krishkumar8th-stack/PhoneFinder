import { Resend } from "resend";

let resendClient;
function getResend() {
  if (!process.env.RESEND_API_KEY) throw new Error("Email service is not configured. Add RESEND_API_KEY.");
  resendClient ??= new Resend(process.env.RESEND_API_KEY);
  return resendClient;
}

export async function sendOtpEmail(email, code, purpose) {
  const ttlMinutes = Number(process.env.OTP_TTL_MINUTES || 5);
  const subject = purpose === "signup" ? "Verify your Phone Finder account" : "Reset your Phone Finder password";
  const heading = purpose === "signup" ? "Your verification code" : "Your password reset code";
  const { data, error } = await getResend().emails.send({
    from: process.env.RESEND_FROM || "Phone Finder <onboarding@resend.dev>",
    to: [email],
    subject,
    text: `${heading}: ${code}. This code expires in ${ttlMinutes} minutes. If you did not request it, ignore this email.`,
    html: `<div style="font-family:Arial,sans-serif;max-width:480px;margin:auto;color:#142033"><h2>${heading}</h2><p>Enter this code in Phone Finder:</p><div style="font-size:32px;font-weight:700;letter-spacing:8px;padding:18px;background:#eef3ff;border-radius:12px;text-align:center">${code}</div><p>This code expires in ${ttlMinutes} minutes. If you did not request it, you can ignore this email.</p><p style="color:#667085;font-size:12px">Phone Finder will never ask you to share this code with another person.</p></div>`
  });
  if (error) {
    // Log provider diagnostics without logging the recipient, OTP, or API key.
    console.error("Resend send failed:", JSON.stringify({
      name: error.name,
      message: error.message,
      statusCode: error.statusCode,
      code: error.code
    }));
    throw new Error("Email provider could not send the message.");
  }
  if (!data?.id) throw new Error("Email provider did not confirm the message.");
}
