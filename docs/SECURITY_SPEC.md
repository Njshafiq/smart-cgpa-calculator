# Security, Privacy & Data Isolation Framework

**Milestone:** v1.0 Production MVP  
**Standard:** OWASP Top 10 Web Application Security, Row-Level Tenant Partitioning, Zero-Exposure Storage

---

## 1. Authentication & Session Security

1. **Password Protection:**
   - User passwords hashed using **BCrypt** with work factor $10$ (adaptive salt).
   - Plaintext passwords never logged, serialized, or stored in application caches.
2. **Stateless JWT Authorization:**
   - Standard HS256 HMAC cryptographic signing using a secret key externalized via `APP_JWT_SECRET`.
   - Claims include `sub` (User UUID), `iat`, and `exp` (24-hour validity).
   - Invalid or expired tokens return HTTP 401 Unauthorized.
3. **Google Identity Services (Client-Side ID-Token Flow):**
   - Frontend utilizes official Google Identity Services (`gsi/client`) initialized with `VITE_GOOGLE_CLIENT_ID`.
   - Authorized JavaScript Origins configured in Google Cloud Console (`http://localhost:5173` and production domain); no Authorized Redirect URIs required.
   - Client sends Google OIDC ID token to `POST /api/auth/google`.
   - Backend cryptographically verifies the token's RSA signature against Google's public JWKS endpoint (`https://www.googleapis.com/oauth2/v3/certs`).
   - Validates audience matches configured `GOOGLE_CLIENT_ID`, issuer is `accounts.google.com` or `https://accounts.google.com`, token is unexpired, and `email_verified == true`.
   - Uses Google's immutable `sub` identifier as the external account identity.
   - Prevents unsafe account linking: rejects any attempt to associate an existing account with a mismatched `sub` identifier (HTTP 409 Conflict).
   - Issues internal session JWT only upon successful signature and claims verification.
4. **Password Reset Tokens:**
   - Generated using cryptographically secure random bytes (`SecureRandom`).
   - Strict 15-minute expiration period.
   - Used tokens are immediately invalidated.

---

## 2. Row-Level Tenant Data Isolation

1. **Spring Security Context Resolution:**
   - All protected controller endpoints extract the user ID via `SecurityUtils.getCurrentUserId()`.
2. **Ownership-Scoped Queries:**
   - Database queries are partitioned by tenant:
     ```java
     semesterRepository.findByUserIdAndSemesterNumber(userId, semesterNumber);
     ```
3. **Cross-Tenant Prevention:**
   - Attempting to mutate or inspect a record belonging to another user returns **HTTP 403 Forbidden** (or HTTP 404 to avoid leaking ID existence). Verified by automated integration test `DataIsolationSecurityTest`.

---

## 3. Marksheet File Storage & Upload Security

1. **Storage Isolation:**
   - Uploaded marksheet documents are saved to dedicated server disk folders partitioned by tenant UUID:
     `uploads/marksheets/{userId}/{fileUuid}.pdf`
   - Files are stored outside the public web root (`/public` or `/static`).
2. **MIME & Payload Safeguards:**
   - Strict Content-Type validation: only `application/pdf`, `image/png`, and `image/jpeg` accepted. Executable files (`.exe`, `.sh`, `.bat`) rejected with HTTP 415.
   - Max file size strictly enforced at 10MB; payloads $> 10\text{MB}$ rejected with HTTP 413.
3. **Ephemeral Guest Handling:**
   - Guest marksheet uploads (`/api/marksheet/parse-guest`) are streamed directly in memory to the parser and discarded without writing to server disk.

