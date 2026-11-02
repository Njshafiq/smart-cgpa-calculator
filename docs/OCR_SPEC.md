# Document Processing & OCR Architecture Specification

**Component:** Marksheet Ingestion & Document Processing Engine  
**Milestone:** v1.0 Production MVP  
**Technologies:** Apache PDFBox 3.0.3, Tess4J 5.13.0 (Tesseract OCR Engine), TwelveMonkeys ImageIO

---

## 1. Modular Processing Architecture

The document processing system follows a strictly decoupled pipeline where parsing, OCR, field extraction, curriculum matching, and confidence evaluation are independent components.

```mermaid
flowchart TD
    Upload[Uploaded File: PDF / PNG / JPG / Mobile Capture] --> Validate[FileValidator: Check MIME & Size <= 10MB]
    Validate --> Route{Is Digital PDF?}
    
    Route -->|Yes| PDFBox[Apache PDFBox TextStripper]
    Route -->|No| Preprocess[Image Preprocessor: Grayscale, Deskew, Contrast]
    Preprocess --> OCR[Tess4J OCR Adapter: Tesseract Engine]
    
    PDFBox --> RawText[Raw Text Stream]
    OCR --> RawText
    
    RawText --> RegexParser[Regex Tokenizer & Layout Matcher]
    RegexParser --> ExtractedData[Parsed Academic Entities]
    
    ExtractedData --> CurrMatch[CurriculumLookupService: Match Code & Title]
    CurrMatch --> Evaluator[ConfidenceEvaluator: Field Scoring]
    
    Evaluator --> ResultDTO[ExtractionResultDto: Payload + Confidence Flags]
    ResultDTO --> ReviewUI[Review & Correction Screen: Student Human-in-the-Loop]
```

---

## 2. Ingestion & Preprocessing Details

1. **File Type Validation:**
   - Supported MIME types: `application/pdf`, `image/png`, `image/jpeg`, `image/jpg`.
   - Max file size: 10MB (`10 * 1024 * 1024` bytes).
   - Rejected files return HTTP 415 (Unsupported Media Type) or HTTP 413 (Payload Too Large).
2. **Image Preprocessing:**
   - Scanned documents or camera snapshots pass through standard grayscale conversion and automatic contrast enhancement to improve OCR recognition rates on dot-matrix or faint university marksheet prints.
3. **Multi-Page Handling:**
   - For multi-page PDF marksheets, Apache PDFBox iterates through all pages concatenating text tokens.

---

## 3. Academic Entity Extraction Rules

### 3.1 Student & Examination Metadata Regex
* **Register Number:** `(?i)(?:register\s*(?:no|number)|reg\s*no)\s*[:\-]?\s*([0-9]{11,12})`
* **Student Name:** `(?i)(?:student\s*name|name)\s*[:\-]?\s*([A-Za-z\s\.]{3,40})`
* **Semester Number:** `(?i)(?:semester|sem)\s*[:\-]?\s*([0-9]{1,2})`
* **Regulation Year:** `(?i)(?:regulation|reg)\s*[:\-]?\s*([0-9]{4})`

### 3.2 Subject Row Matching (Anna University Formats)
* **Standard Tabular Format:**  
  `([A-Z]{2,4}[0-9]{3,5})\s+([A-Za-z0-9\s\-\.,&]{3,60}?)\s+([0-9](?:\.[0-9])?)\s+(O|A\+|A|B\+|B|C|RA|SA|W)(?:\b|$)`
  - Group 1: Subject Code (e.g. `CS3351`)
  - Group 2: Subject Name (e.g. `Digital Principles and Computer Organization`)
  - Group 3: Credits (e.g. `4.0`)
  - Group 4: Grade (e.g. `A+`)
* **Abbreviated Format (Missing Credits):**  
  `([A-Z]{2,4}[0-9]{3,5})\s+([A-Za-z0-9\s\-\.,&]{3,60}?)\s+(O|A\+|A|B\+|B|C|RA|SA|W)(?:\b|$)`
  - In this format, credits are missing from the printout. The parser matches the subject code against `CurriculumLookupService` to prefill official credits, and flags the field as `needsConfirmation = true` if unresolved.

---

## 4. Confidence Evaluation Algorithm

Each extracted subject is evaluated independently across 4 dimensions:

$$\text{Confidence Score} = 1.0 - \Delta_{\text{code}} - \Delta_{\text{grade}} - \Delta_{\text{credit}} - \Delta_{\text{name}}$$

Where:
* $\Delta_{\text{code}} = 0.35$ if the subject code does not match standard Anna University pattern (`^[A-Z]{2,4}[0-9]{3,5}$`).
* $\Delta_{\text{grade}} = 0.35$ if the grade token is unrecognized.
* $\Delta_{\text{credit}} = 0.20$ if credits are missing or invalid ($\le 0$ or $> 12$).
* $\Delta_{\text{name}} = 0.15$ if subject title is empty or unverified.

### Uncertainty Flagging Rules (IMP-04 & Zero-Silent-Errors)
- If individual subject confidence $< 0.85$, set `needsConfirmation = true`.
- If overall document average confidence $< 0.85$, set `needsManualReview = true` on the parent result.
- The UI renders amber highlight banners and prevents automatic saving until the student explicitly confirms or corrects flagged values.

