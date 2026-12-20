# Phone Finder Backend

Optional cloud API for Phone Finder. The Android BLE scanner, advertiser, GATT connection, foreground location service and Room database remain local and independent; this service does not replace them.

## Stack
- Node.js 20+
- Express REST API
- MongoDB Atlas (Mongoose)
- Email OTP through Resend
- bcrypt password hashing and JWT sessions

## Local setup
1. Install Node.js 20 or newer.
2. Open a terminal in `phone-finder-backend`.
3. Run `npm install`.
4. Copy `.env.example` to `.env`.
5. Fill in `MONGODB_URI`, a random `JWT_SECRET` (32+ characters), `RESEND_API_KEY`, and `RESEND_FROM`.
6. Run `npm test`, then `npm run dev`.

The API listens on port 5000 by default. Check `GET http://localhost:5000/health`.

## Resend email setup
Create a Resend account and API key. For initial testing, Resend's onboarding sender can only deliver to permitted/verified test recipients; to send to arbitrary users, configure and verify a domain you control and use its sender address in `RESEND_FROM`. Check Resend's current free-plan quota and restrictions before launch. Email delivery is not guaranteed to remain free at every usage level.

## Authentication endpoints

All request/response bodies are JSON.

### Request signup OTP
`POST /api/auth/signup/request-otp`
```json
{ "email": "you@example.com" }
```

### Verify OTP and create account
`POST /api/auth/signup/verify-otp`
```json
{ "email": "you@example.com", "code": "123456", "name": "Krish", "password": "at-least-8-characters" }
```
Returns a JWT token and basic user profile.

### Login
`POST /api/auth/login`
```json
{ "email": "you@example.com", "password": "your-password" }
```

### Request password-reset OTP
`POST /api/auth/password/request-otp`
```json
{ "email": "you@example.com" }
```

### Reset password
`POST /api/auth/password/reset`
```json
{ "email": "you@example.com", "code": "123456", "newPassword": "new-at-least-8-character-password" }
```

### Current user
`GET /api/auth/me` with header `Authorization: Bearer <token>`.

## Security included
- OTP is six digits, stored as a SHA-256 hash, expires after five minutes, and is single-use.
- Resend cooldown and maximum five verification attempts per code.
- Passwords are hashed with bcrypt (12 rounds).
- JWT secret is required and must be at least 32 characters.
- Helmet headers, JSON body limit, and API rate limiting.
- Generic OTP request responses reduce account/email enumeration.
- Never commit `.env`, API keys, database credentials or JWT secrets.

## Android API URL configuration

The Android client reads `PHONE_FINDER_API_BASE_URL` from a Gradle project property. Once the backend is deployed with HTTPS, add this line to your **local** Gradle user properties file (do not commit it):

```properties
PHONE_FINDER_API_BASE_URL=https://your-real-api-host/
```

The API host must be the real deployed HTTPS host. The repository intentionally has no fake/default production URL. Until configured and deployed, account requests from the app will show a configuration error; local BLE and GPS functions remain available.

## Important before Android integration
This is the first authentication milestone, not the complete cloud-sync backend. The Android app is not yet wired to these endpoints. Device pairing, consent-based location sync, location history APIs, production deployment, verified email domain, and end-to-end Android tests are separate follow-up work. Keep local BLE and local location history usable if the network or cloud API is unavailable.

For local Android emulator testing, the host machine is usually reachable at `http://10.0.2.2:5000`; for a physical phone, use the computer's LAN IP while both are on the same trusted Wi-Fi. Do not ship plain HTTP; production must use HTTPS.
