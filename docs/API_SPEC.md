# REST API Specifications: Smart CGPA Platform

**Version:** 1.0.0  
**Format:** RESTful JSON APIs conforming to RFC 7807 `ProblemDetails`  
**Security:** Stateless JWT via HTTP Bearer Authentication Header

---

## 1. Authentication & User Profile Endpoints

### 1.1 User Registration
* **Endpoint:** `POST /api/auth/register`
* **Access:** Public
* **Request:**
  ```json
  {
    "email": "student@annauniv.edu",
    "password": "Password123!",
    "fullName": "Saravanan M",
    "university": "Anna University",
    "college": "College of Engineering Guindy",
    "department": "Computer Science & Engineering",
    "regulation": "2021",
    "admissionYear": 2021,
    "registerNumber": "111421104050"
  }
  ```
* **Response (201 Created):**
  ```json
  {
    "token": "eyJhbGciOiJIUzI1NiJ9...",
    "userId": "9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d",
    "email": "student@annauniv.edu",
    "fullName": "Saravanan M"
  }
  ```
* **Errors:** `400 Bad Request` (Validation Failure), `409 Conflict` (Email already registered).

### 1.2 User Login
* **Endpoint:** `POST /api/auth/login`
* **Access:** Public
* **Request:** `{ "email": "student@annauniv.edu", "password": "Password123!" }`
* **Response (200 OK):** Returns JWT token and student profile.
* **Errors:** `401 Unauthorized` (Invalid credentials).

### 1.3 Google OAuth2 / Identity Services Token Exchange
* **Endpoint:** `POST /api/auth/google`
* **Access:** Public
* **Flow:** Client-side Google Identity Services (GIS) ID-token flow. The frontend captures Google ID token (`credential`) and sends it directly.
* **Request:**
  ```json
  {
    "idToken": "eyJhbGciOiJSUzI1NiIs..."
  }
  ```
* **Validation:** Backend verifies cryptographic signature using Google's public keys (JWKS), validates token expiration (`exp`), ensures issuer is `accounts.google.com` or `https://accounts.google.com`, checks audience against configured `GOOGLE_CLIENT_ID`, and requires verified email (`email_verified = true`).
* **Response (200 OK):**
  ```json
  {
    "token": "eyJhbGciOiJIUzI1NiJ9...",
    "userId": "9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d",
    "email": "student@annauniv.edu",
    "fullName": "Google Student"
  }
  ```
* **Errors:**
  * `400 Bad Request`: Empty ID token, unconfigured client ID, or missing required claims.
  * `401 Unauthorized`: Token verification failed (bad signature, expired token, issuer mismatch, or audience mismatch).
  * `409 Conflict`: Unsafe account linking attempt (email already linked to a different Google account).

### 1.4 Password Reset Request & Confirmation
* **Endpoint:** `POST /api/auth/forgot-password`
  * **Request:** `{ "email": "student@annauniv.edu" }`
  * **Response (200 OK):** `{ "message": "Password reset token dispatched." }`
* **Endpoint:** `POST /api/auth/reset-password`
  * **Request:** `{ "token": "uuid_reset_token", "newPassword": "NewPassword123!" }`
  * **Response (200 OK):** `{ "message": "Password updated successfully." }`
  * **Errors:** `400 Bad Request` (Token invalid or expired > 15 mins).

---

## 2. Marksheet Upload & Extraction Endpoints

### 2.1 Authenticated Marksheet Upload
* **Endpoint:** `POST /api/marksheet/upload`
* **Access:** Authenticated (Bearer JWT)
* **Consumes:** `multipart/form-data` (`file: MultipartFile`)
* **Response (200 OK):**
  ```json
  {
    "fileId": "6f2e1a3d-4c5b-6a7e-8f9a-0b1c2d3e4f5a",
    "fileName": "Sem3_Marksheet.pdf",
    "contentType": "application/pdf",
    "sizeBytes": 204850,
    "extraction": {
      "registerNumber": "111421104050",
      "studentName": "SARAVANAN M",
      "semesterNumber": 3,
      "regulationYear": "2021",
      "overallConfidence": 0.96,
      "needsManualReview": false,
      "subjects": [
        {
          "subjectCode": "CS3351",
          "subjectName": "Digital Principles and Computer Organization",
          "credits": 4.0,
          "grade": "A+",
          "confidence": 0.95,
          "needsConfirmation": false,
          "confirmationReason": null
        }
      ],
      "warnings": []
    }
  }
  ```
* **Errors:** `413 Payload Too Large` (> 10MB), `415 Unsupported Media Type`.

### 2.2 Ephemeral Guest Marksheet Parse
* **Endpoint:** `POST /api/marksheet/parse-guest`
* **Access:** Public
* **Consumes:** `multipart/form-data`
* **Response (200 OK):** Identical `extraction` payload, but the file is processed in memory and discarded without persisting to server storage.

---

## 3. Academic Records & Persistence Endpoints

### 3.1 Get Student Academic History
* **Endpoint:** `GET /api/records/semesters`
* **Access:** Authenticated (Owner Only)
* **Response (200 OK):** Array of all saved semesters, subject attempts, SGPA, CGPA, and attempt flags.

### 3.2 Save / Update Semester Record
* **Endpoint:** `POST /api/records/semesters`
* **Access:** Authenticated (Owner Only)
* **Request:**
  ```json
  {
    "semesterNumber": 3,
    "regulationYear": "2021",
    "forceOverwrite": false,
    "subjects": [
      {
        "subjectCode": "CS3351",
        "subjectName": "Digital Principles and Computer Organization",
        "credits": 4.0,
        "grade": "A+",
        "isBacklog": false
      }
    ]
  }
  ```
* **Response (201 Created):** Persisted semester record with recalculated SGPA/CGPA.
* **Errors:** `409 Conflict` if semester already exists and `forceOverwrite = false`.

### 3.3 Guest Data Migration
* **Endpoint:** `POST /api/records/migrate`
* **Access:** Authenticated (Owner Only)
* **Request:** Array of guest semester objects exported from browser storage.
* **Response (200 OK):** `{ "migratedSemesters": 3, "status": "SUCCESS" }`

### 3.4 Get Revision History
* **Endpoint:** `GET /api/records/semesters/{id}/revisions`
* **Access:** Authenticated (Owner Only)
* **Response (200 OK):** List of past modifications, previous SGPA/CGPA, new SGPA/CGPA, timestamps, and explanatory reasons.

