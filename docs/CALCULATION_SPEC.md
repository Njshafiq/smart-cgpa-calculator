# Official University Calculation & Curriculum Specification

**Jurisdiction:** Anna University (Chennai, India) & Affiliated Non-Autonomous Colleges  
**Regulations Covered:** Regulation 2017, Regulation 2021 & Academic Regulations 2025  
**Status:** Authoritative Foundation Document for Smart CGPA Platform

---

## 1. Grade-Point Scale & Definitions

### 1.1 Regulation 2021 (Current)
Under Regulation 2021 Clause 12:

| Letter Grade | Grade Point ($GP$) | Marks Range | Description | Result Impact |
|:---:|:---:|:---:|:---|:---|
| **O** | **10** | 91 – 100 | Outstanding | Earns Course Credits |
| **A+** | **9** | 81 – 90 | Excellent | Earns Course Credits |
| **A** | **8** | 71 – 80 | Very Good | Earns Course Credits |
| **B+** | **7** | 61 – 70 | Good | Earns Course Credits |
| **B** | **6** | 51 – 60 | Average | Earns Course Credits |
| **C** | **5** | 41 – 50 | Pass *(New in R2021)* | Earns Course Credits |
| **RA** | **0** | < 41 | Reappearance Required (Fail) | Arrear (0 Credits Earned, 0 GP) |
| **SA** | **0** | — | Shortage of Attendance | Course must be re-registered |
| **W** | **0** | — | Withdrawal | Does not affect GPA negatively |

### 1.2 Regulation 2017
| Letter Grade | Grade Point ($GP$) | Description |
|:---:|:---:|:---|
| **O** | **10** | Outstanding |
| **A+** | **9** | Excellent |
| **A** | **8** | Very Good |
| **B+** | **7** | Good |
| **B** | **6** | Average (minimum pass; no C grade in R2017) |
| **RA** | **0** | Reappearance Required (Fail) |
| **SA** | **0** | Shortage of Attendance |
| **W** | **0** | Withdrawal |

### 1.3 Academic Regulations 2025
| Letter Grade | Grade Point ($GP$) | Description |
|:---:|:---:|:---|
| **S** | **10** | Outstanding |
| **A+** | **9** | Excellent |
| **A** | **8** | Very Good |
| **B+** | **7** | Good |
| **B** | **6.5** | Above Average |
| **C+** | **6** | Average |
| **C** | **5** | Satisfactory |
| **U** | **0** | Re-appearance |
| **SA** | **0** | Shortage of Attendance |
| **WC** | **0** | Withdrawal of Course |

---

## 2. Mathematical Calculation Formulas

### 2.1 Semester Grade Point Average (SGPA)
The SGPA is over passed/cleared courses only: failed (RA/U), absent (SA/AB) and withdrawn (W/WD/WC) courses are excluded from numerator and denominator until cleared. With no passed subjects, GPA is unavailable (null / —), never 0.00:

$$\text{SGPA} = \frac{\sum_{i=1}^{N} (C_i \times GP_i)}{\sum_{i=1}^{N} C_i}$$

Where:
* $C_i$ = Credits assigned to the $i^{\text{th}}$ course.
* $GP_i$ = Grade points secured in the $i^{\text{th}}$ course.
* $N$ = Number of courses passed/cleared in that semester.
* **Rounding Rule:** The resulting decimal is rounded to exactly two decimal places using **Half-Up Rounding** (`ROUND_HALF_UP` in Java `BigDecimal`, e.g., 8.345 rounds to 8.35; 8.344 rounds to 8.34).

### 2.2 Cumulative Grade Point Average (CGPA)
The CGPA is computed considering all courses registered and successfully passed from the 1st semester up to the current semester:

$$\text{CGPA} = \frac{\sum_{j=1}^{M} (C_j \times GP_j)}{\sum_{j=1}^{M} C_j}$$

Where:
* $M$ = Total number of courses successfully passed across all completed semesters.
* **Audit Courses & Zero-Credit Courses:** Courses with credit = 0 or non-credit courses (e.g., personality development, physical education, induction) are strictly excluded from the divisor and numerator.
* **Half-Up Rounding:** Exactly two decimal places.

### 2.3 Official Percentage Conversion
Under official Anna University regulations:

$$\text{Percentage (\%)} = \text{CGPA} \times 10$$

---

## 3. Backlog, Arrear & Retake Rules

1. **Attempt Recording:** When a student scores `RA` (or `U`), the grade point earned in that attempt is 0.
2. **Arrear Clearance Recalculation (Rule REC-05):**
   - When the student clears the arrear in a subsequent semester, the passing grade point replaces the `0` grade point for that course.
   - The historical SGPA of the semester in which the course was originally registered is updated to reflect the cleared grade.
   - The overall cumulative CGPA is recalculated across all cleared courses.
   - Both the initial failed attempt and the cleared attempt are permanently logged in the attempt history table (`subjects` with `attempt_number` and `is_cleared = true`).
3. **Audit Revision Trail (Rule REC-06):**
   - Every modification to an existing semester’s SGPA/CGPA creates an entry in `academic_revision_history` with:
     - `previous_sgpa`, `new_sgpa`
     - `previous_cgpa`, `new_cgpa`
     - `change_reason` (e.g., "Arrear cleared: CS3351 cleared with grade B+ on attempt 2")
     - `timestamp`

---

## 4. Authoritative Core Curricula Reference (Anna University 2021 - CSE Baseline)

Every subject displayed must obey Rule D-21: `[subject_code] — [subject_name]`.

| Semester | Subject Code | Subject Name | Credits |
|:---:|:---:|:---|:---:|
| 1 | **HS3152** | Professional English - I | 3.0 |
| 1 | **MA3151** | Matrices and Calculus | 4.0 |
| 1 | **PH3151** | Engineering Physics | 3.0 |
| 1 | **CY3151** | Engineering Chemistry | 3.0 |
| 1 | **GE3151** | Problem Solving and Python Programming | 3.0 |
| 1 | **GE3152** | Heritage of Tamils / தமிழர் மரபு | 1.0 |
| 1 | **GE3171** | Problem Solving and Python Programming Laboratory | 2.0 |
| 1 | **BS3171** | Physics and Chemistry Laboratory | 2.0 |
| 1 | **GE3172** | English Laboratory | 1.0 |
| 2 | **HS3252** | Professional English - II | 2.0 |
| 2 | **MA3251** | Statistics and Numerical Methods | 4.0 |
| 2 | **PH3256** | Physics for Information Science | 3.0 |
| 2 | **BE3251** | Basic Electrical and Electronics Engineering | 3.0 |
| 2 | **GE3251** | Engineering Graphics | 4.0 |
| 2 | **CS3251** | Programming in C | 3.0 |
| 2 | **GE3252** | Tamils and Technology / தமிழரும் தொழில்நுட்பமும் | 1.0 |
| 2 | **GE3271** | Engineering Practices Laboratory | 2.0 |
| 2 | **CS3271** | Programming in C Laboratory | 2.0 |
| 3 | **MA3354** | Discrete Mathematics | 4.0 |
| 3 | **CS3351** | Digital Principles and Computer Organization | 4.0 |
| 3 | **CS3352** | Foundations of Data Science | 3.0 |
| 3 | **CS3301** | Data Structures | 3.0 |
| 3 | **CS3391** | Object Oriented Programming | 3.0 |
| 3 | **CS3311** | Data Structures Laboratory | 1.5 |
| 3 | **CS3381** | Object Oriented Programming Laboratory | 1.5 |
| 3 | **CS3361** | Data Science Laboratory | 2.0 |
| 4 | **CS3452** | Theory of Computation | 3.0 |
| 4 | **CS3491** | Artificial Intelligence and Machine Learning | 4.0 |
| 4 | **CS3492** | Database Management Systems | 3.0 |
| 4 | **CS3401** | Algorithms | 4.0 |
| 4 | **CS3451** | Operating Systems | 3.0 |
| 4 | **GE3451** | Environmental Sciences and Sustainability | 2.0 |
| 4 | **CS3461** | Operating Systems Laboratory | 1.5 |
| 4 | **CS3481** | Database Management Systems Laboratory | 1.5 |

