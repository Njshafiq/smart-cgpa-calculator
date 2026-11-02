# Phase 2: Verified Calculation Engine, Curriculum Rules & Parity Verification — Summary

## Accomplishments

1. **Deterministic Java Calculation Engine (`CALC-01`, `CALC-02`, `ASST-03`)**:
   - Implemented `CalculationService` and `CalculationServiceImpl` with `BigDecimal` arithmetic and `RoundingMode.HALF_UP` to two decimal places.
   - Anna University Regulation 2021: `O`=10, `A+`=9, `A`=8, `B+`=7, `B`=6, `C`=5, `RA`=0, `SA`=0, `W`=0.
   - Anna University Regulation 2017: `S`=10, `A`=9, `B`=8, `C`=7, `D`=6, `E`=5, `U`=0, `SA`=0, `W`=0.
   - Official percentage equivalent formula: $\text{Percentage} = \text{CGPA} \times 10$.
   - Exposed REST endpoints: `POST /api/calculator/sgpa` and `POST /api/calculator/cgpa`.

2. **Frontend Reactive Calculation Engine (`CALC-04`)**:
   - Ported calculations to `frontend/src/utils/calculator.ts` with floating-point-safe decimal rounding (`Number(Math.round(Number(val + "e+2")) + "e-2")`).
   - Built interactive real-time `CalculatorWidget.tsx` embedded in the UI with dynamic course addition, grade selection, and arrear flagging.

3. **Curriculum Lookup Service (`CURR-01`, `CURR-05`, `CRED-01`)**:
   - Seeded `backend/src/main/resources/data/curriculumData.json` with official B.E. Computer Science courses.
   - Created `CurriculumLookupService` matching subject code and regulation to official subject name and credits.

4. **Automated Cross-Stack Parity Verification (`CALC-04`)**:
   - Created `shared/test-vectors/calculation-test-vectors.json` containing 10 rigorous test cases covering edge-case decimal boundaries, single-arrears, all-arrears, fractional credits, and mixed regulations.
   - **Backend Verification**: `ParityCalculationTest.java` passed all 10 vectors.
   - **Frontend Verification**: `parityCalculation.test.ts` passed all 10 vectors with **0.00 discrepancy**.

