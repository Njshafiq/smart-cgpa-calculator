# Curriculum sources

`backend/src/main/resources/data/curriculumData.json` contains only subject
details (code, name, credits, semester, department, regulation, category)
extracted from official Anna University curriculum PDFs on
cac.annauniv.edu. Full curriculum PDFs are not committed; the extracted
JSON (~450 KB) keeps Render free-tier startup light. Page-image evidence
PDFs bundled in this folder cover R2021 CSE and IT only; other
departments/regulations resolve subjects from the JSON without page
evidence.

## Regulation 2021 (extracted 2026-12-31)

| Department | Official source (cac.annauniv.edu) | Subjects extracted |
|---|---|---|
| CSE | `aidetails/afug_2021_fu/Revised/IandC/B.E.CSE.pdf` | 217 |
| IT | bundled `R2021_IT.pdf` (official AU R2021 IT curriculum, already in repo) | 215 |
| ECE | `aidetails/afug_2021_fu/Revised/IandC/B.E.ECE.pdf` | 216 |
| EEE | `aidetails/afug_2021_fu/Revised/EEE/B.E. EEE.pdf` | 207 |
| MECH | `aidetails/afug_2021_fu/Revised/Mech/B.E.Mech.pdf` | 220 |
| CIVIL | `aidetails/afug_2021_fu/Revised/Civil/BE.Civil.pdf` | 218 |
| AIML | `aidetails/afug_2021_fu/Revised/IandC/old II/B.E.Cse (AIML).pdf` | 212 |

Counts include core subjects (semesters 1–8), professional electives,
open electives, management electives and mandatory subjects (0 credits).

## Regulation 2017 (extracted 2027-01-01)

| Department | Official source (cac.annauniv.edu) | Subjects extracted |
|---|---|---|
| CSE | `aidetails/afug_2017_fu/01.B.E. CSE final.pdf` | 93 |
| IT | `aidetails/afug_2017_fu/02. B.TECH IT final.pdf` | 93 |
| ECE | `aidetails/afug_2017_fu/03. B.E. ECE final.pdf` | 89 |
| EEE | `aidetails/afug_2017_fu/01. B.E.EEE.pdf` | 90 |
| MECH | `aidetails/afug_2017_fu/3. B.E. Mech .pdf` | 83 |
| CIVIL | `aidetails/afug_2017_fu/01.B.E.Civil.pdf` | 92 |
| AIML | — programme did not exist under Regulation 2017 — | 0 |

Counts include core subjects (semesters 1–8) and professional electives
listed in the official PDFs. Open-elective slots have no subject codes in
these PDFs, so no open-elective subjects are included for R2017.

## Regulation 2025 (extracted 2027-01-01)

Regulation 2025 is real: it applies to students admitted from AY 2025–26
at non-autonomous affiliated colleges. The official PDFs below print
subject codes for semesters 1–4 only; semester 5–8 subjects are listed by
name without codes, so only coded subjects (semesters 1–4) are included.
A "Revised 1, 2026" version for AY 2026–27 also exists on the same site;
the original R2025 PDFs below were used.

| Department | Official source (cac.annauniv.edu) | Subjects extracted |
|---|---|---|
| CSE | `aidetails/afug_2025_fu/CSIE/BE CSE.pdf` | 33 |
| IT | `aidetails/afug_2025_fu/CSIE/B.Tech. IT .pdf` | 32 |
| ECE | `aidetails/afug_2025_fu/ECE/B.E ECE.pdf` | 35 |
| EEE | `aidetails/afug_2025_fu/EEE/B.E. EEE.pdf` | 37 |
| MECH | `aidetails/afug_2025_fu/Mech/B.E. Mechanical Engineering.pdf` | 35 |
| CIVIL | `aidetails/afug_2025_fu/Civil/B.E. Civil Engineering .pdf` | 39 |
| AIML | `aidetails/afug_2025_fu/CSIE/B.E. CSE (AI & ML).pdf` | 33 |

## Not sourced

Departments without an official affiliated-college PDF extracted yet
(Aeronautical, Automobile, Biotechnology, Chemical, Mechatronics,
Robotics, Biomedical, Food Technology, EIE/ICE, CSBS, CSE (Data
Science), Computer Science and Design, AI & Data Science, Cyber
Security, etc.) get no curriculum correction rather than another
department's subjects.
