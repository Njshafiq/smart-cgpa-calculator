# Frontend Screen Specifications & User Experience Contract

**Product:** Smart CGPA Calculator & Academic Tracking Platform  
**Target Framework:** React 18 (Vite, TypeScript, Tailwind CSS, Lucide Icons)  
**Authoritative UI Rules:**
- **Rule D-21:** Wherever a subject code is displayed, its complete subject name must accompany it: `[subject_code] — [subject_name]`.
- **Zero Silent Errors:** Unverified extraction, low-confidence fields (< 85%), or duplicate semesters require explicit student confirmation.

---

## Screen Inventory & Navigation Hierarchy

```mermaid
flowchart TD
    Landing["1. Landing Page (/)"] --> Calculator["2. Instant GPA Calculator (/calculator)"]
    Landing --> Auth["3. Login / Register Modal (/auth)"]
    Calculator --> MarksheetUpload["4. Marksheet Upload Modal"]
    MarksheetUpload --> ReviewCorrection["5. Marksheet Review & Correction Screen (/marksheet/review)"]
    ReviewCorrection --> Calculator
    ReviewCorrection --> Dashboard["6. Student Academic Dashboard (/dashboard)"]
    Auth --> MigrationPrompt["7. Guest-to-Account Migration Modal"]
    MigrationPrompt --> Dashboard
    Dashboard --> SemesterHistory["8. Semester History & Subject Management (/history)"]
    Dashboard --> ProfileSettings["9. Student Profile & Settings (/profile)"]
```

---

## Detailed Screen Specifications

### Screen 1: Landing Page (`/`)
* **Purpose:** Introduce the platform value proposition to engineering students.
* **Header / Navigation:**
  * Logo: **Smart CGPA**
  * Links: Features, Supported Regulations (2021 & 2017), Verified Departments.
  * CTA Buttons: `Try as Guest (Instant)`, `Sign In / Register`.
* **Hero Section:**
  * Headline: *"Accurate, Trustworthy CGPA Calculation & Marksheet Tracking for Engineering Students"*
  * Subtitle: *"Upload your marksheet or calculate instantly. Never guess credits. Verified for Anna University."*
  * Quick-start CTA: `Open Calculator (No Sign-in Required)`.

### Screen 2: Instant GPA Calculator (`/calculator`)
* **Purpose:** Instant SGPA calculation without forced login or mobile number.
* **Components:**
  1. `RegulationSelector`: Dropdown switching between Regulation 2021 (O to C, RA) and 2017 (S to E, U).
  2. `SemesterSelector`: Tabs for Semesters 1 through 8.
  3. `SubjectTable`:
     * Columns: Subject Code (`CS3351`), Subject Name (`Digital Principles`), Credits (input / auto), Grade (dropdown), Grade Points (read-only), Actions.
     * Enforces Rule D-21: Badge with full subject title beside code.
  4. `LiveResultSummaryCard`: Real-time calculation of Total Credits Registered, Credits Cleared, **Calculated SGPA**, and Percentage (`SGPA * 10`).
* **Storage Integration:** Syncs automatically to `localStorage` (`smartcgpa:guest:semesters`).
* **Empty State:** Shows empty placeholder row: *"No subjects added yet. Click 'Add Subject' or 'Import Marksheet' to begin."*

### Screen 3: Marksheet Upload Modal
* **Trigger:** Click `Import Marksheet` button.
* **Component:** `MarksheetUploader.tsx`
* **Layout & States:**
  * Drag-and-drop zone with dotted border and upload icon.
  * Chips: `PDF`, `PNG`, `JPG` (Max: 10MB).
  * *Uploading / Parsing State:* Animated spinner with progressive status:
    `"Reading marksheet..."` ➔ `"Extracting text and subjects..."` ➔ `"Matching Anna University curriculum..."`
  * *Error State:* Banner showing specific error (e.g. *"File exceeds 10MB limit"* or *"Only PDF, PNG, and JPEG files are supported"*).

### Screen 4: Marksheet Review & Correction Screen (`/marksheet/review`)
* **Purpose:** Inspect and correct extracted subjects before saving.
* **Student Meta Card:** Extracted Register Number (`111421104050`), Student Name, Semester, Regulation.
* **Uncertainty Banner (`UncertaintyBanner.tsx`):**
  * Displayed if `overallConfidence < 0.85` or any row requires confirmation.
  * Message: *"⚠️ 2 fields have low OCR confidence or missing credits. Please verify them before proceeding."*
* **Editable Subject Table (`ReviewSubjectTable.tsx`):**
  * Low-confidence rows highlighted in amber.
  * Inline editable cells for Subject Code, Subject Name, Credits, and Grade.
  * Unverified electives show yellow badge: *"Unverified elective — please confirm credits"*.
* **Actions:** `Discard Upload` (aborts to calculator), `Confirm & Save`.

### Screen 5: Authentication & Migration Dialogs
* **LoginForm:** Email & password fields, Google OAuth button, `Forgot password?` link.
* **RegisterForm:** Full Name, Email, Password, University, College, Department, Regulation, Admission Year, Register Number. *Zero phone number field.*
* **GuestMigrationPrompt:** Appears after signup/login if guest local records exist:
  *"You have 2 semesters calculated as a guest. Would you like to save them to your account now?"*
  Buttons: `Migrate to My Account (Recommended)` or `Keep as Separate Guest Data`.
* **ForgotPasswordModal:** Input email ➔ sends token ➔ input token & new password.

### Screen 6: Student Academic Dashboard (`/dashboard`)
* **Components:**
  1. `MetricCardsRow`: Current CGPA (e.g. `8.45 / 10.00`), Overall Percentage (`84.5%`), Total Credits Earned (`69 / 160`), Active Arrears count.
  2. `SemesterProgressionChart`: Interactive line/bar chart displaying SGPA across completed semesters.
  3. `SemesterHistoryAccordion`: Expandable list of semesters with full subject breakdown enforcing Rule D-21.
  4. `RevisionHistoryModal`: Explains result adjustments (e.g. *"2026-10-30: SGPA updated from 7.10 to 8.25 due to Arrear Clearance in CS3351"*).
  5. `TargetCgpaPlanner`: Input target CGPA (e.g. `8.50`) ➔ simulates future grades needed in remaining semesters. Clearly labelled as simulation estimate.
