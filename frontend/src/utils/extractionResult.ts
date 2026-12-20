/**
 * Shape of the backend ExtractionResultDto fields the uploader/review UI
 * care about (round 2 added extractionWarnings + timedOut).
 */
export interface ExtractionResultLike {
  isAcademicDocument?: boolean;
  subjects?: unknown[] | null;
  needsManualReview?: boolean;
  extractionWarnings?: string[] | null;
  timedOut?: boolean;
}

/**
 * Whether an extraction response should be rejected as "not an academic
 * document" by the uploader gate.
 *
 * A partial result (server parse deadline hit / extraction queue full) is
 * returned as HTTP 200 with empty subjects, timedOut=true,
 * needsManualReview=true and extractionWarnings explaining what happened.
 * It must reach the review screen (manual entry + warning banner), not be
 * thrown away as "No academic subject records found" -- and it must never
 * be mistaken for a wake failure worth auto-retrying.
 */
export function shouldRejectExtractionResult(
  data: ExtractionResultLike | null | undefined,
): boolean {
  if (!data) return true;
  const hasSubjects = Array.isArray(data.subjects) && data.subjects.length > 0;
  if (hasSubjects || data.isAcademicDocument) return false;
  if (data.timedOut || data.needsManualReview) return false;
  if (Array.isArray(data.extractionWarnings) && data.extractionWarnings.length > 0) {
    return false;
  }
  return true;
}
