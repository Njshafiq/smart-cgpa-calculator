# OTP email setup (Brevo HTTPS)

Render free tier blocks outbound SMTP, so password-reset OTP emails are sent
through Brevo's HTTPS API (port 443) when configured. SMTP remains a fallback.

## One-time setup (account owner only)
1. Create a free account at https://www.brevo.com (300 emails/day free).
2. In Brevo: Settings → Senders & IP → add and verify your sender email
   (click the verification link Brevo mails you).
3. In Brevo: SMTP & API → API Keys → create a key. Copy it once.
4. In Render → backend service → Environment, add:
   - `BREVO_API_KEY` = the key from step 3 (paste in Render only, never in chat/code)
   - `BREVO_SENDER_EMAIL` = the verified sender email from step 2
   - `BREVO_SENDER_NAME` = `Smart CGPA` (optional)
5. Save → Render redeploys. Test: app → Forgot password → OTP should arrive
   within seconds; code valid 10 minutes, single use.

If Brevo env vars are absent, the backend falls back to SMTP
(`SPRING_MAIL_HOST/USERNAME/PASSWORD`); with neither configured, OTP requests
fail with "Email service is unavailable" and a startup warning is logged.
