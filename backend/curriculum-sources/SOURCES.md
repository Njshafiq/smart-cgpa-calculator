# Curriculum sources

`backend/src/main/resources/data/curriculumData.json` is extracted from the
official Anna University Regulation 2021 curriculum PDFs below (extracted
2026-12-31). The large PDFs are not committed for every department; the
extracted JSON (~300 KB) keeps Render free-tier startup light. Page-image
evidence PDFs bundled in this folder cover CSE and IT only; other
departments resolve subjects from the JSON without page evidence.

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
Regulation 2017 currently covers 4 CSE subjects only.

Not yet sourced (no official R2021 affiliated-college PDF extracted yet):
Aeronautical, Automobile, Biotechnology, Chemical, Mechatronics, Robotics,
Biomedical, Food Technology, EIE/ICE, CSBS, CSE (Data Science), Computer
Science and Design, AI & Data Science, Cyber Security. Students in those
departments get no curriculum correction rather than another department's
subjects.
