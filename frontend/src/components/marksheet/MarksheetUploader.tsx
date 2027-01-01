import React, { useState, useRef, useEffect } from 'react';
import {
  UploadCloud,
  AlertCircle,
  Loader2,
  CheckCircle2,
  FileText,
  Image as ImageIcon,
  X,
  RefreshCw,
  Sparkles,
  ArrowRight,
  Plus,
  Trash2,
} from 'lucide-react';
import { authService } from '../../services/authService';
import {
  apiUrl,
  clientIdHeaders,
  fetchWithBusyRetry,
  fetchWithTimeout,
  fetchWithWakeAndBusyRetry,
  isBusyPartialResult,
  isParseTimeoutError,
  isServerWakeFailure,
  serverBusyFinalMessage,
  serverWakeFinalMessage,
  SERVER_BUSY_MESSAGE,
  SERVER_WAKING_MESSAGE,
  wakeBackendOnce,
} from '../../config/api';
import { runBrowserOcr, cancelBrowserOcr, BrowserOcrCancelledError } from '../../utils/browserOcr';
import { loadClientCurriculum, enrichSubjectsWithClientCurriculum } from '../../utils/clientCurriculum';
import { shouldRejectExtractionResult } from '../../utils/extractionResult';
import { compressImageForUpload } from '../../utils/imageCompress';

export interface UploadedMarksheetResult {
  id: string;
  file: File;
  status: 'pending' | 'uploading' | 'completed' | 'error';
  errorMessage?: string;
  /** Transient progress note, e.g. while waiting for a sleeping server to wake. */
  statusMessage?: string;
  data?: any;
}

interface MarksheetUploaderProps {
  onExtractionComplete?: (data: any) => void;
  onBatchComplete?: (results: any[]) => void;
  isGuest?: boolean;
}

export const MarksheetUploader: React.FC<MarksheetUploaderProps> = ({
  onExtractionComplete,
  onBatchComplete,
  isGuest = false,
}) => {
  const [isDragging, setIsDragging] = useState(false);
  const [fileQueue, setFileQueue] = useState<UploadedMarksheetResult[]>([]);
  const [isProcessing, setIsProcessing] = useState(false);
  const [globalError, setGlobalError] = useState<string | null>(null);
  // Default OFF: AI Vision must never be pre-enabled while consent is
  // unchecked. The student opts in, then grants consent.
  const [useAiExtraction, setUseAiExtraction] = useState(false);
  const [aiConsentGranted, setAiConsentGranted] = useState(false);
  // Hybrid extraction: printed marksheets / result screenshots are read
  // on the student's phone first (browser OCR, no server load); weak
  // results, handwriting and PDFs use the existing server parse queue.
  const [documentKind, setDocumentKind] = useState<'printed' | 'handwritten'>('printed');
  const fileInputRef = useRef<HTMLInputElement>(null);

  // Result-day spike rule: the printed/screenshot guest flow must need
  // zero backend calls when phone OCR is confident, so the backend is
  // woken only when the student picks the handwritten/PDF path (which
  // always uses the server) — not on upload-screen open.
  useEffect(() => {
    if (documentKind === 'handwritten') wakeBackendOnce();
  }, [documentKind]);

  const formatFileSize = (bytes: number) => {
    if (bytes < 1024) return bytes + ' B';
    if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + ' KB';
    return (bytes / (1024 * 1024)).toFixed(1) + ' MB';
  };

  const handleDrag = (e: React.DragEvent) => {
    e.preventDefault();
    e.stopPropagation();
    if (e.type === 'dragenter' || e.type === 'dragover') {
      setIsDragging(true);
    } else if (e.type === 'dragleave') {
      setIsDragging(false);
    }
  };

  const handleDrop = (e: React.DragEvent) => {
    e.preventDefault();
    e.stopPropagation();
    setIsDragging(false);
    if (e.dataTransfer.files && e.dataTransfer.files.length > 0) {
      addFilesToQueue(Array.from(e.dataTransfer.files));
    }
  };

  const handleFileInput = (e: React.ChangeEvent<HTMLInputElement>) => {
    const files = e.target.files ? Array.from(e.target.files) : [];
    // Always clear the input value: browsers fire no change event when the
    // user re-selects the same file, so after a consent block (or a removed
    // / failed file) picking that same marksheet again silently did
    // nothing. Resetting here makes every selection a fresh change event.
    e.target.value = '';
    if (files.length > 0) {
      addFilesToQueue(files);
    }
  };

  const addFilesToQueue = (newFiles: File[]) => {
    setGlobalError(null);
    if (useAiExtraction && !aiConsentGranted) {
      setGlobalError('Consent required: Please accept the AI privacy disclosure below before uploading for Gemini extraction, or uncheck "Enable AI Vision" to use local OCR only.');
      return;
    }
    const validTypes = ['application/pdf', 'image/png', 'image/jpeg', 'image/jpg'];
    const validItems: UploadedMarksheetResult[] = [];

    for (const f of newFiles) {
      if (!validTypes.includes(f.type)) {
        setGlobalError(`Skipped "${f.name}": Unsupported format. Only PDF, PNG, JPG allowed.`);
        continue;
      }
      if (f.size > 15 * 1024 * 1024) {
        setGlobalError(`Skipped "${f.name}": File exceeds 15MB limit.`);
        continue;
      }
      validItems.push({
        id: `${f.name}-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
        file: f,
        status: 'pending',
      });
    }

    if (validItems.length > 0) {
      setFileQueue((prev) => {
        const updated = [...prev, ...validItems];
        // Trigger auto-processing of pending files
        setTimeout(() => processNextInQueue(updated), 50);
        return updated;
      });
    }
  };

  const processNextInQueue = async (currentQueue: UploadedMarksheetResult[]) => {
    const pendingItem = currentQueue.find((item) => item.status === 'pending');
    if (!pendingItem) {
      setIsProcessing(false);
      return;
    }

    setIsProcessing(true);
    let stageTimers: ReturnType<typeof setTimeout>[] = [];

    // Mark as uploading
    setFileQueue((prev) =>
      prev.map((item) => (item.id === pendingItem.id ? { ...item, status: 'uploading' } : item))
    );

    try {
      if (useAiExtraction && !aiConsentGranted) {
        throw new Error('AI extraction blocked: student consent was not granted for Google Gemini processing.');
      }
      // Phone-first path for printed marksheets / result screenshots.
      // A clear result never reaches the server; a weak one falls
      // through to the server parse below with a plain message.
      const isImageFile = pendingItem.file.type.startsWith('image/');
      if (documentKind === 'printed' && isImageFile) {
        const setPhoneStage = (statusMessage: string) =>
          setFileQueue((prev) =>
            prev.map((item) => (item.id === pendingItem.id ? { ...item, statusMessage } : item))
          );
        setPhoneStage('Phone-laye read pandren… (first time konjam download aagum)');
        try {
          const outcome = await runBrowserOcr(pendingItem.file, ({ progress }) => {
            const pct = Math.round(Math.max(0, Math.min(1, progress)) * 100);
            setPhoneStage(`Phone-laye read pandren… ${pct}%`);
          });
          if (outcome.decision.route === 'browser') {
            const r = outcome.result;
            // Official names/credits from the static CDN curriculum —
            // still zero backend calls. Failure leaves credits null
            // and review falls back to the evidence endpoint.
            let enrichedSubjects;
            try {
              const entries = await loadClientCurriculum();
              enrichedSubjects = enrichSubjectsWithClientCurriculum(
                r.subjects, entries, r.regulationYear, r.department,
              );
            } catch {
              enrichedSubjects = r.subjects.map((sub) => ({
                ...sub, credits: null, creditSource: 'UNVERIFIED' as const,
              }));
            }
            const extractedPayload = {
              isAcademicDocument: true,
              needsManualReview: true,
              timedOut: false,
              semesterNumber: r.semesterNumber || 1,
              regulationYear: r.regulationYear || '2021',
              registerNumber: r.registerNumber || '',
              department: r.department || '',
              universityName: 'Anna University',
              overallConfidence:
                r.meanConfidence !== null ? r.meanConfidence / 100 : null,
              extractionWarnings: [
                'Subjects were read on your phone (browser OCR) — please check each subject and grade before saving. Credits are filled from the official curriculum in review.',
              ],
              rawText: r.rawText,
              extractionSource: 'BROWSER_OCR',
              browserOcrElapsedMs: outcome.elapsedMs,
              id: pendingItem.id,
              uploadId: pendingItem.id,
              fileName: pendingItem.file.name,
              fileSize: pendingItem.file.size,
              subjects: enrichedSubjects.map((sub) => ({
                ...sub,
                originalCredits: sub.credits,
              })),
              uploadedFile: pendingItem.file,
              fileUrl: URL.createObjectURL(pendingItem.file),
              fileType: pendingItem.file.type,
              isSaved: false,
            };
            setFileQueue((prev) => {
              const updated = prev.map((item) =>
                item.id === pendingItem.id
                  ? { ...item, status: 'completed' as const, statusMessage: undefined, data: extractedPayload }
                  : item
              );
              setTimeout(() => processNextInQueue(updated), 100);
              return updated;
            });
            return;
          }
          setPhoneStage('Phone-la clear-ah read aagala, server queue-ku anupuren — konjam wait pannu, crash aagadhu…');
        } catch (ocrErr) {
          if (ocrErr instanceof BrowserOcrCancelledError) {
            throw new Error('Cancelled. Tap Retry when you are ready.');
          }
          // Engine/download/timeout failure: server parse below is the
          // safety net, never a dead end for the student.
          setPhoneStage('Phone OCR mudiyala, server-ku anupuren — konjam wait pannu…');
        }
      }
      // Downscale large phone photos before upload (<=1800px JPEG);
      // PDFs pass through unchanged, failures keep the original file.
      // The original stays in the queue item for preview.
      setFileQueue((prev) =>
        prev.map((item) =>
          item.id === pendingItem.id ? { ...item, statusMessage: 'Preparing image…' } : item
        )
      );
      const uploadFile = await compressImageForUpload(pendingItem.file);
      const setStage = (statusMessage: string) =>
        setFileQueue((prev) =>
          prev.map((item) => (item.id === pendingItem.id ? { ...item, statusMessage } : item))
        );
      // Honest progress stages: the exact backend route (Gemini Vision vs
      // OCR) is decided server-side, so image stages name both possibilities
      // instead of claiming one; PDFs go through PDF text / Tesseract OCR.
      const isPdf = pendingItem.file.type === 'application/pdf';
      setStage('Uploading…');
      stageTimers = [
        setTimeout(() => setStage('Checking document…'), 1500),
        setTimeout(
          () =>
            setStage(
              isPdf
                ? 'PDF / Tesseract OCR working…'
                : useAiExtraction
                  ? 'Gemini Vision / OCR working…'
                  : 'Tesseract OCR working…'
            ),
          4000
        ),
        setTimeout(() => setStage('Extracting subjects…'), 9000),
      ];
      // Fresh FormData per attempt: a consumed request body must never be reused.
      const buildFormData = () => {
        const formData = new FormData();
        formData.append('file', uploadFile);
        formData.append('aiConsent', String(useAiExtraction && aiConsentGranted));
        return formData;
      };

      const token = !isGuest ? authService.getToken() : null;
      const isActuallyGuest = isGuest || !token;
      // Stable per-browser id for backend admission/fair-use limits; the
      // same value is sent on every retry of this file.
      const clientHeaders = clientIdHeaders();
      const showStatus = (statusMessage: string) => () =>
        setFileQueue((prev) =>
          prev.map((item) =>
            item.id === pendingItem.id ? { ...item, statusMessage } : item
          )
        );
      const showWaking = showStatus(SERVER_WAKING_MESSAGE);
      const showBusy = showStatus(SERVER_BUSY_MESSAGE);

      // Guest parse is ephemeral/read-only, so auto-retry while the free-tier
      // server wakes (502/503/504 or network drop) and while it is busy
      // (429 or the 200 "Server is busy" partial). Authenticated upload is
      // NOT wake-retried: a gateway error can arrive after the server stored
      // the upload, and re-POSTing could duplicate records — the user gets a
      // clear message and the manual Retry button instead. Busy/429 IS
      // auto-retried for upload too: admission happens before any upload is
      // stored, so a busy rejection leaves nothing to duplicate.
      //
      // Both paths get a per-attempt parse timeout (~120s, fetchWithTimeout)
      // so a hanging backend cannot spin forever. A timeout is NOT retried:
      // it surfaces its clear message on this queue item (with the manual
      // Retry button) instead of starting more retries.
      const postGuest = () =>
        fetchWithWakeAndBusyRetry(
          () =>
            fetchWithTimeout(apiUrl('/api/marksheet/parse-guest'), {
              method: 'POST',
              headers: clientHeaders,
              body: buildFormData(),
            }),
          { onWakeRetry: showWaking, onBusyRetry: showBusy }
        );

      const postUpload = () =>
        fetchWithBusyRetry(
          () =>
            fetchWithTimeout(apiUrl('/api/marksheet/upload'), {
              method: 'POST',
              headers: { Authorization: `Bearer ${token}`, ...clientHeaders },
              body: buildFormData(),
            }),
          { onRetry: showBusy }
        );

      // Preserve the clear timeout message as-is; only translate exhausted
      // wake/network failures into the server-waking message.
      const mapFetchError = (err: unknown): unknown => {
        if (isParseTimeoutError(err)) return err;
        if (isServerWakeFailure(null, err)) return new Error(serverWakeFinalMessage(null));
        return err;
      };

      let res: Response;
      try {
        res = isActuallyGuest ? await postGuest() : await postUpload();
      } catch (err) {
        throw mapFetchError(err);
      }

      if (!res.ok && (res.status === 401 || res.status === 403) && !isActuallyGuest) {
        authService.clearSession();
        let fallbackRes: Response;
        try {
          fallbackRes = await postGuest();
        } catch (err) {
          throw mapFetchError(err);
        }
        if (fallbackRes.ok) {
          res = fallbackRes;
        } else if (fallbackRes.status === 429) {
          // Busy retries already exhausted inside postGuest.
          throw new Error(serverBusyFinalMessage(fallbackRes.status));
        } else if (isServerWakeFailure(fallbackRes.status)) {
          throw new Error(serverWakeFinalMessage(fallbackRes.status));
        } else {
          const err = await fallbackRes.json().catch(() => ({}));
          throw new Error(err.detail || err.message || `Server returned ${fallbackRes.status}`);
        }
      }

      if (!res.ok) {
        if (res.status === 429) {
          // Busy retries already exhausted; offer the manual Retry button.
          throw new Error(serverBusyFinalMessage(res.status));
        }
        if (isServerWakeFailure(res.status)) {
          throw new Error(serverWakeFinalMessage(res.status));
        }
        const err = await res.json().catch(() => ({}));
        throw new Error(err.detail || err.message || `Server returned ${res.status}`);
      }

      stageTimers.forEach(clearTimeout);
      const data = await res.json();

      // A busy partial reaching here has exhausted its auto-retries: the
      // file was never processed (admission precedes storage), so surface a
      // clear busy error with manual Retry instead of an empty review.
      if (isBusyPartialResult(data)) {
        throw new Error(serverBusyFinalMessage(res.status));
      }

      // Other partial results (timedOut / needsManualReview / extractionWarnings,
      // HTTP 200 with empty subjects) go to review for manual entry instead
      // of being rejected here -- see shouldRejectExtractionResult.
      if (shouldRejectExtractionResult(data)) {
        throw new Error('No academic subject records found in this document.');
      }

      const extractedPayload = {
        ...data,
        id: pendingItem.id,
        uploadId: data.uploadId || pendingItem.id,
        fileName: pendingItem.file.name,
        fileSize: pendingItem.file.size,
        subjects: (data.subjects || []).map((s: any) => ({
          ...s,
          originalCredits: s.credits,
          creditSource:
            s.creditSource ||
            (s.credits !== null && s.credits !== undefined && !isNaN(Number(s.credits))
              ? 'VERIFIED'
              : 'UNVERIFIED'),
        })),
        uploadedFile: pendingItem.file,
        fileUrl: URL.createObjectURL(pendingItem.file),
        fileType: pendingItem.file.type,
        isSaved: false,
      };

      setFileQueue((prev) => {
        const updated = prev.map((item) =>
          item.id === pendingItem.id
            ? { ...item, status: 'completed' as const, statusMessage: undefined, data: extractedPayload }
            : item
        );
        setTimeout(() => processNextInQueue(updated), 100);
        return updated;
      });
    } catch (err: any) {
      stageTimers.forEach(clearTimeout);
      setFileQueue((prev) => {
        const updated = prev.map((item) =>
          item.id === pendingItem.id
            ? { ...item, status: 'error' as const, statusMessage: undefined, errorMessage: err.message || 'Extraction failed' }
            : item
        );
        setTimeout(() => processNextInQueue(updated), 100);
        return updated;
      });
    }
  };

  const handleRetryItem = (id: string) => {
    setFileQueue((prev) => {
      const updated = prev.map((item) =>
        item.id === id ? { ...item, status: 'pending' as const, errorMessage: undefined, statusMessage: undefined } : item
      );
      setTimeout(() => processNextInQueue(updated), 50);
      return updated;
    });
  };

  const handleRemoveItem = (id: string) => {
    setFileQueue((prev) => prev.filter((item) => item.id !== id));
  };

  const handleClearAll = () => {
    setFileQueue([]);
    setGlobalError(null);
  };

  const completedItems = fileQueue.filter((item) => item.status === 'completed' && item.data);
  const pendingCount = fileQueue.filter((item) => item.status === 'pending' || item.status === 'uploading').length;

  const handleProceedToReview = () => {
    if (completedItems.length === 0) return;

    if (onBatchComplete) {
      onBatchComplete(completedItems.map((item) => item.data));
    } else if (onExtractionComplete) {
      onExtractionComplete(completedItems[0].data);
    }
  };

  return (
    <div className="space-y-4">
      {/* Upload Zone Card */}
      <div className="bg-white dark:bg-slate-900 rounded-3xl border border-slate-200/90 dark:border-slate-700 p-6 sm:p-7 shadow-xs space-y-5">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <div>
            <div className="flex items-center gap-2">
              <h2 className="font-bold text-slate-900 dark:text-slate-100 text-lg sm:text-xl tracking-tight">
                Import Marksheets
              </h2>
              <span className="inline-flex items-center gap-1 text-[11px] font-semibold px-2.5 py-0.5 rounded-full bg-amber-50 dark:bg-amber-950/50 text-amber-700 dark:text-amber-300 border border-amber-200/70 dark:border-amber-800">
                <Sparkles className="w-3 h-3 text-amber-600 dark:text-amber-400" /> Multi-File & Vision OCR
              </span>
            </div>
            <p className="text-xs sm:text-sm text-slate-500 dark:text-slate-400 mt-0.5">
              Drag & drop semester grade sheets, PDFs, or scanned photos. Subjects and grades are extracted automatically.
            </p>
          </div>

          {fileQueue.length > 0 && (
            <button
              type="button"
              onClick={handleClearAll}
              aria-label="Clear all files in queue"
              className="text-xs font-semibold text-slate-400 dark:text-slate-500 hover:text-rose-600 dark:hover:text-rose-400 transition flex items-center gap-1 self-start sm:self-auto"
            >
              <Trash2 className="w-3.5 h-3.5" /> Clear Queue
            </button>
          )}
        </div>

        {globalError && (
          <div
            role="alert"
            className="p-3.5 text-xs sm:text-sm text-rose-800 dark:text-rose-300 bg-rose-50/90 dark:bg-rose-950/50 rounded-2xl border border-rose-200 dark:border-rose-800 flex items-center gap-2.5"
          >
            <AlertCircle className="w-4 h-4 shrink-0 text-rose-600 dark:text-rose-400" />
            <span>{globalError}</span>
          </div>
        )}

        {/* Document kind: phone OCR first for printed/screenshots */}
        <div
          role="radiogroup"
          aria-label="Document type"
          className="grid grid-cols-2 gap-2 rounded-2xl border border-slate-200/90 dark:border-slate-700 bg-transparent p-2"
        >
          <button
            type="button"
            role="radio"
            aria-checked={documentKind === 'printed'}
            onClick={() => setDocumentKind('printed')}
            className={`rounded-xl px-3 py-2.5 text-left text-xs sm:text-sm font-semibold transition ${
              documentKind === 'printed'
                ? 'bg-amber-600 text-white shadow-xs'
                : 'text-slate-700 dark:text-slate-200 hover:bg-slate-100/70 dark:hover:bg-slate-800/70'
            }`}
          >
            Printed / result screenshot
            <span className={`block text-[11px] font-medium mt-0.5 ${documentKind === 'printed' ? 'text-amber-50' : 'text-slate-500 dark:text-slate-400'}`}>
              Phone-laye fast-ah read aagum, server wait illa
            </span>
          </button>
          <button
            type="button"
            role="radio"
            aria-checked={documentKind === 'handwritten'}
            onClick={() => setDocumentKind('handwritten')}
            className={`rounded-xl px-3 py-2.5 text-left text-xs sm:text-sm font-semibold transition ${
              documentKind === 'handwritten'
                ? 'bg-amber-600 text-white shadow-xs'
                : 'text-slate-700 dark:text-slate-200 hover:bg-slate-100/70 dark:hover:bg-slate-800/70'
            }`}
          >
            Handwritten / PDF
            <span className={`block text-[11px] font-medium mt-0.5 ${documentKind === 'handwritten' ? 'text-amber-50' : 'text-slate-500 dark:text-slate-400'}`}>
              Server read pannum, konjam wait aagalam
            </span>
          </button>
        </div>

        {/* AI Privacy & Consent Notice */}
        <div className="bg-slate-50 dark:bg-slate-800/70 border border-slate-200/90 dark:border-slate-700 rounded-2xl p-4 space-y-3">
          <div className="flex items-start gap-3">
            <Sparkles className="w-5 h-5 text-amber-600 dark:text-amber-400 shrink-0 mt-0.5" />
            <div className="space-y-1 text-xs sm:text-sm flex-1">
              <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2">
                <span className="font-bold text-slate-800 dark:text-slate-200">AI-Powered Marksheet Extraction (Google Gemini)</span>
                <label className="inline-flex items-center gap-1.5 cursor-pointer text-xs font-semibold text-slate-600 dark:text-slate-400">
                  <input
                    type="checkbox"
                    checked={useAiExtraction}
                    onChange={(e) => {
                      setUseAiExtraction(e.target.checked);
                      if (!e.target.checked) setGlobalError(null);
                    }}
                    className="rounded border-slate-300 dark:border-slate-600 text-amber-600 dark:text-amber-400 focus:ring-amber-500 cursor-pointer"
                  />
                  <span>Enable AI Vision</span>
                </label>
              </div>
              <p className="text-slate-600 dark:text-slate-400 text-xs leading-relaxed">
                When AI Vision is enabled, marksheet images and extracted grades are transmitted securely to Google Gemini for optical recognition under Google's enterprise API data-handling terms. No student data is retained by Google to train public AI models.
              </p>
            </div>
          </div>

          {useAiExtraction && (
            <div className="pt-2 border-t border-slate-200/80 dark:border-slate-700 flex items-start gap-2.5">
              <input
                id="ai-privacy-consent"
                type="checkbox"
                checked={aiConsentGranted}
                onChange={(e) => {
                  setAiConsentGranted(e.target.checked);
                  if (e.target.checked) setGlobalError(null);
                }}
                className="mt-0.5 rounded border-slate-300 dark:border-slate-600 text-amber-600 dark:text-amber-400 focus:ring-amber-500 cursor-pointer"
              />
              <label htmlFor="ai-privacy-consent" className="text-xs text-slate-700 dark:text-slate-300 cursor-pointer select-none">
                <span className="font-semibold text-slate-900 dark:text-slate-100">Required Consent:</span> I consent to transmitting marksheet images to Google Gemini for academic data extraction.
              </label>
            </div>
          )}
        </div>

        {/* Drag & Drop Area */}
        <div
          onDragEnter={handleDrag}
          onDragLeave={handleDrag}
          onDragOver={handleDrag}
          onDrop={handleDrop}
          onClick={() => fileInputRef.current?.click()}
          tabIndex={0}
          role="button"
          aria-label="Upload marksheet files via drag and drop or browsing"
          onKeyDown={(e) => {
            if (e.key === 'Enter' || e.key === ' ') {
              e.preventDefault();
              fileInputRef.current?.click();
            }
          }}
          className={`border-2 border-dashed rounded-2xl p-7 sm:p-9 text-center transition-all cursor-pointer relative overflow-hidden focus-visible:ring-2 focus-visible:ring-amber-500 focus-visible:outline-none ${
            isDragging
              ? 'border-amber-600 bg-amber-50/70 dark:bg-amber-950/50 scale-[0.995]'
              : 'border-slate-300 dark:border-slate-600 hover:border-amber-400 hover:bg-amber-50/20 dark:hover:bg-amber-950/50 bg-slate-50/50 dark:bg-slate-800/50'
          }`}
        >
          <input
            ref={fileInputRef}
            type="file"
            multiple
            accept=".pdf,image/png,image/jpeg,image/jpg"
            onChange={handleFileInput}
            className="hidden"
          />

          <div className="space-y-3 pointer-events-none">
            <div className="w-12 h-12 rounded-2xl bg-amber-100 dark:bg-amber-900/50 text-amber-600 dark:text-amber-400 flex items-center justify-center mx-auto shadow-inner">
              {isProcessing ? (
                <Loader2 className="w-6 h-6 animate-spin" />
              ) : (
                <UploadCloud className="w-6 h-6" />
              )}
            </div>

            <div>
              <p className="text-sm sm:text-base font-semibold text-slate-800 dark:text-slate-200">
                <span className="text-amber-600 dark:text-amber-400 font-bold hover:underline">Choose files</span> or drag and drop semester marksheets
              </p>
              <p className="text-xs text-slate-400 dark:text-slate-500 mt-1">
                Single or multiple files • PDF, PNG, JPG up to 15MB each
              </p>
            </div>
          </div>
        </div>

        {/* Queue Items List */}
        {fileQueue.length > 0 && (
          <div className="space-y-3 pt-1">
            <div className="flex items-center justify-between text-xs font-semibold text-slate-500 dark:text-slate-400 px-1">
              <span>
                <span role="status" aria-live="polite">Queue Status: {completedItems.length} of {fileQueue.length} files parsed{pendingCount > 0 ? ' — server busy/waking retries run automatically; use Retry if a file errors' : ''}</span>
              </span>
              {pendingCount > 0 && (
                <span className="flex items-center gap-1.5 text-amber-600 dark:text-amber-400 font-medium">
                  <Loader2 className="w-3.5 h-3.5 animate-spin" /> Parsing document...
                </span>
              )}
            </div>

            <div className="grid gap-2 max-h-64 overflow-y-auto pr-1">
              {fileQueue.map((item) => {
                const isPdf = item.file.type === 'application/pdf';
                return (
                  <div
                    key={item.id}
                    className={`flex items-center justify-between p-3 rounded-2xl border transition-all text-xs sm:text-sm ${
                      item.status === 'completed'
                        ? 'bg-emerald-50/40 dark:bg-emerald-950/50 border-emerald-200/80 dark:border-emerald-800 text-emerald-950 dark:text-emerald-200'
                        : item.status === 'error'
                        ? 'bg-rose-50/50 dark:bg-rose-950/40 border-rose-200 dark:border-rose-800 text-rose-950 dark:text-rose-200'
                        : item.status === 'uploading'
                        ? 'bg-amber-50/40 dark:bg-amber-950/50 border-amber-200 dark:border-amber-800 text-amber-950 dark:text-amber-200'
                        : 'bg-slate-50 dark:bg-slate-800/70 border-slate-200 dark:border-slate-700 text-slate-800 dark:text-slate-200'
                    }`}
                  >
                    <div className="flex items-center gap-3 min-w-0 pr-2">
                      <div
                        className={`w-8 h-8 rounded-xl flex items-center justify-center shrink-0 ${
                          isPdf ? 'bg-rose-100 dark:bg-rose-900/50 text-rose-600 dark:text-rose-400' : 'bg-blue-100 dark:bg-blue-900/50 text-blue-600 dark:text-blue-400'
                        }`}
                      >
                        {isPdf ? <FileText className="w-4 h-4" /> : <ImageIcon className="w-4 h-4" />}
                      </div>

                      <div className="min-w-0">
                        <p className="font-semibold text-slate-800 dark:text-slate-200 truncate text-xs sm:text-sm">
                          {item.file.name}
                        </p>
                        <div className="flex items-center gap-2 text-[11px] text-slate-500 dark:text-slate-400 mt-0.5">
                          <span className="font-mono">{formatFileSize(item.file.size)}</span>
                          {item.status === 'completed' && item.data && (
                            <>
                              <span>•</span>
                              <span className="font-semibold text-emerald-700 dark:text-emerald-300">
                                Sem {item.data.semesterNumber || '?'} • {item.data.subjects?.length || 0} subjects found
                              </span>
                            </>
                          )}
                          {item.status === 'error' && (
                            <>
                              <span>•</span>
                              {/* Not truncated: timeout/wake messages carry actionable advice (Retry, smaller/clearer image). */}
                              <span className="text-rose-600 dark:text-rose-400 break-words">{item.errorMessage}</span>
                            </>
                          )}
                          {item.status === 'uploading' && item.statusMessage && (
                            <>
                              <span>•</span>
                              <span className="text-amber-700 dark:text-amber-300 font-semibold break-words" role="status" aria-live="polite">{item.statusMessage}</span>
                            </>
                          )}
                        </div>
                      </div>
                    </div>

                    <div className="flex items-center gap-2 shrink-0">
                      {item.status === 'completed' && (
                        <span className="inline-flex items-center gap-1 text-[11px] font-bold px-2 py-0.5 rounded-full bg-emerald-100 dark:bg-emerald-900/50 text-emerald-800 dark:text-emerald-300">
                          <CheckCircle2 className="w-3 h-3" /> Ready
                        </span>
                      )}

                      {item.status === 'uploading' && (
                        <>
                          <span className="inline-flex items-center gap-1.5 text-[11px] font-medium text-amber-700 dark:text-amber-300 px-2 py-0.5">
                            <Loader2 className="w-3.5 h-3.5 animate-spin" /> Parsing...
                          </span>
                          <button
                            type="button"
                            onClick={() => cancelBrowserOcr()}
                            aria-label={`Cancel phone OCR for ${item.file.name}`}
                            className="inline-flex items-center gap-1 px-2 py-1 text-[11px] font-bold text-slate-600 dark:text-slate-300 hover:text-rose-600 dark:hover:text-rose-400 rounded-lg hover:bg-white dark:hover:bg-slate-800 transition"
                          >
                            Cancel
                          </button>
                        </>
                      )}

                      {item.status === 'error' && (
                        <button
                          type="button"
                          onClick={() => handleRetryItem(item.id)}
                          aria-label={`Retry extraction for ${item.file.name}`}
                          className="inline-flex items-center gap-1 px-2 py-1 text-[11px] font-bold text-slate-500 dark:text-slate-400 hover:text-amber-600 dark:hover:text-amber-400 rounded-lg hover:bg-white dark:hover:bg-slate-800 transition"
                        >
                          <RefreshCw className="w-3.5 h-3.5" /> Retry
                        </button>
                      )}

                      <button
                        type="button"
                        onClick={() => handleRemoveItem(item.id)}
                        aria-label={`Remove ${item.file.name}`}
                        className="p-1.5 text-slate-400 dark:text-slate-500 hover:text-rose-600 dark:hover:text-rose-400 rounded-lg hover:bg-white dark:hover:bg-slate-800 transition"
                      >
                        <X className="w-3.5 h-3.5" />
                      </button>
                    </div>
                  </div>
                );
              })}
            </div>
          </div>
        )}

        {/* Action Controls */}
        <div className="flex flex-col sm:flex-row items-center justify-between gap-3 pt-3 border-t border-slate-100 dark:border-slate-800">
          <button
            type="button"
            onClick={() => fileInputRef.current?.click()}
            className="w-full sm:w-auto px-4 py-2 text-xs font-semibold text-slate-700 dark:text-slate-300 bg-slate-100 dark:bg-slate-800 hover:bg-slate-200/80 dark:hover:bg-slate-700/80 rounded-xl transition flex items-center justify-center gap-1.5"
          >
            <Plus className="w-3.5 h-3.5" /> Select More Marksheets
          </button>

          {completedItems.length > 0 && (
            <button
              type="button"
              onClick={handleProceedToReview}
              className="w-full sm:w-auto px-6 py-2.5 text-xs sm:text-sm font-bold text-white bg-amber-600 hover:bg-amber-700 rounded-xl shadow-xs transition flex items-center justify-center gap-2 hover:shadow-amber-200"
            >
              <span>
                Review & Confirm {completedItems.length} Marksheet{completedItems.length > 1 ? 's' : ''}
              </span>
              <ArrowRight className="w-4 h-4" />
            </button>
          )}
        </div>
      </div>
    </div>
  );
};
