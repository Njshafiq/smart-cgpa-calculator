/**
 * Browser OCR runner (Tesseract.js, lazy-loaded).
 *
 * Nothing here is in the initial bundle: `tesseract.js` is dynamically
 * imported only when a student actually picks a printed marksheet /
 * result screenshot, and the worker script, WASM core and English
 * language data download on that first use and are then cached by the
 * browser (language data in IndexedDB via cacheMethod 'write').
 *
 * First-download size, measured 2027-01-01 from the CDNs below:
 * worker script ~28 KB (brotli), SIMD-LSTM WASM core ~1.12 MB
 * (brotli), fast English data ~1.98 MB (gzip) — about 3.1 MB once,
 * then cached. A clean result screenshot never reaches the server, so
 * 50 students uploading at once load 50 phones, not the free backend.
 *
 * Screenshot preprocessing: result screenshots have small table text,
 * so we do NOT aggressively downscale (that kills small text). Images
 * keep up to 2400px on the long side, narrow screenshots are upscaled
 * 2x, and a light grayscale + contrast stretch helps Tesseract without
 * binarising thin strokes away. Status bars / app chrome in the
 * screenshot are tolerated by the row parser, which only accepts
 * subject-code + grade rows.
 */
import {
  parseBrowserOcrText,
  decideBrowserOcrRoute,
  type BrowserOcrParseResult,
  type BrowserOcrRouteDecision,
} from './browserOcrParse';

export interface BrowserOcrProgress {
  /** 0..1 */
  progress: number;
  status: string;
}

export interface BrowserOcrOutcome {
  result: BrowserOcrParseResult;
  decision: BrowserOcrRouteDecision;
  /** Wall-clock ms for preprocessing + OCR on this device. */
  elapsedMs: number;
}

export const BROWSER_OCR_TIMEOUT_MS = 60_000;
/** Long-side cap for OCR input; higher than the 1800px upload cap so
 *  small screenshot table text survives. */
export const BROWSER_OCR_MAX_LONGEST_SIDE = 2400;
/** Screenshots narrower than this are upscaled before OCR. */
export const BROWSER_OCR_UPSCALE_BELOW_WIDTH = 1200;

const FAST_ENG_LANG_PATH = 'https://tessdata.projectnaptha.com/4.0.0_fast';

export class BrowserOcrCancelledError extends Error {
  constructor() {
    super('Phone OCR cancelled.');
    this.name = 'BrowserOcrCancelledError';
  }
}

type TesseractWorker = {
  recognize: (
    image: Blob | string,
  ) => Promise<{ data: { text: string; confidence: number; words?: Array<{ text: string; confidence: number }> } }>;
  terminate: () => Promise<unknown>;
};

let workerPromise: Promise<TesseractWorker> | null = null;
let cancelCurrent: (() => void) | null = null;

async function getWorker(
  onProgress?: (p: BrowserOcrProgress) => void,
): Promise<TesseractWorker> {
  if (!workerPromise) {
    workerPromise = (async () => {
      const { createWorker } = await import('tesseract.js');
      const worker = await createWorker('eng', undefined, {
        langPath: FAST_ENG_LANG_PATH,
        cacheMethod: 'write',
        gzip: true,
        logger: (m: { status: string; progress: number }) => {
          onProgress?.({ status: m.status, progress: m.progress });
        },
      });
      return worker as unknown as TesseractWorker;
    })();
    // A failed first download must not poison later attempts.
    workerPromise.catch(() => {
      workerPromise = null;
    });
  }
  return workerPromise;
}

/** Cancel the in-flight phone OCR, if any. The worker is terminated so
 *  a stuck recognition cannot keep burning the student's battery; the
 *  next attempt recreates it from cached assets. */
export function cancelBrowserOcr(): void {
  cancelCurrent?.();
}

/**
 * Prepare an image for screenshot OCR: white background, grayscale,
 * gentle contrast stretch, size kept large enough for small table
 * text. Any failure returns the original file untouched.
 */
export async function preprocessForBrowserOcr(file: File): Promise<Blob> {
  try {
    const bitmap = await createImageBitmap(file);
    const longest = Math.max(bitmap.width, bitmap.height);
    let scale = 1;
    if (longest > BROWSER_OCR_MAX_LONGEST_SIDE) {
      scale = BROWSER_OCR_MAX_LONGEST_SIDE / longest;
    } else if (bitmap.width < BROWSER_OCR_UPSCALE_BELOW_WIDTH) {
      scale = Math.min(2, BROWSER_OCR_UPSCALE_BELOW_WIDTH / bitmap.width);
    }
    const width = Math.max(1, Math.round(bitmap.width * scale));
    const height = Math.max(1, Math.round(bitmap.height * scale));
    const canvas = document.createElement('canvas');
    canvas.width = width;
    canvas.height = height;
    const ctx = canvas.getContext('2d', { willReadFrequently: true });
    if (!ctx) {
      bitmap.close?.();
      return file;
    }
    ctx.fillStyle = '#ffffff';
    ctx.fillRect(0, 0, width, height);
    ctx.imageSmoothingEnabled = true;
    ctx.imageSmoothingQuality = 'high';
    ctx.drawImage(bitmap, 0, 0, width, height);
    bitmap.close?.();

    const imageData = ctx.getImageData(0, 0, width, height);
    const px = imageData.data;
    // Contrast stretch around the observed luminance range, clamped so
    // near-blank screenshots are not amplified into noise.
    let min = 255;
    let max = 0;
    for (let i = 0; i < px.length; i += 16) {
      const lum = 0.299 * px[i] + 0.587 * px[i + 1] + 0.114 * px[i + 2];
      if (lum < min) min = lum;
      if (lum > max) max = lum;
    }
    const range = Math.max(80, max - min);
    for (let i = 0; i < px.length; i += 4) {
      const lum = 0.299 * px[i] + 0.587 * px[i + 1] + 0.114 * px[i + 2];
      const stretched = Math.max(0, Math.min(255, ((lum - min) / range) * 255));
      px[i] = stretched;
      px[i + 1] = stretched;
      px[i + 2] = stretched;
      px[i + 3] = 255;
    }
    ctx.putImageData(imageData, 0, 0);
    const blob = await new Promise<Blob | null>((resolve) =>
      canvas.toBlob(resolve, 'image/png'),
    );
    return blob || file;
  } catch {
    return file;
  }
}

/**
 * Run phone OCR on one image and apply the confidence gate. Throws
 * BrowserOcrCancelledError on cancel, or a plain Error on timeout /
 * engine failure — callers fall back to the server parse either way
 * (except cancel, which the student asked for).
 */
export async function runBrowserOcr(
  file: File,
  onProgress?: (p: BrowserOcrProgress) => void,
): Promise<BrowserOcrOutcome> {
  const startedAt = performance.now();
  onProgress?.({ status: 'preparing image', progress: 0 });
  const image = await preprocessForBrowserOcr(file);
  const worker = await getWorker(onProgress);

  const outcome = await new Promise<{ data: { text: string; confidence: number; words?: Array<{ text: string; confidence: number }> } }>(
    (resolve, reject) => {
      let settled = false;
      const timer = setTimeout(() => {
        if (settled) return;
        settled = true;
        cancelCurrent = null;
        // Terminate so the stuck job stops; next run recreates worker.
        workerPromise = null;
        void worker.terminate().catch(() => {});
        reject(new Error('Phone OCR took too long — server check needed.'));
      }, BROWSER_OCR_TIMEOUT_MS);
      cancelCurrent = () => {
        if (settled) return;
        settled = true;
        clearTimeout(timer);
        cancelCurrent = null;
        workerPromise = null;
        void worker.terminate().catch(() => {});
        reject(new BrowserOcrCancelledError());
      };
      worker.recognize(image).then(
        (res) => {
          if (settled) return;
          settled = true;
          clearTimeout(timer);
          cancelCurrent = null;
          resolve(res);
        },
        (err) => {
          if (settled) return;
          settled = true;
          clearTimeout(timer);
          cancelCurrent = null;
          reject(err instanceof Error ? err : new Error(String(err)));
        },
      );
    },
  );

  const result = parseBrowserOcrText(outcome.data.text, {
    meanConfidence: outcome.data.confidence,
    words: outcome.data.words,
  });
  return {
    result,
    decision: decideBrowserOcrRoute(result),
    elapsedMs: Math.round(performance.now() - startedAt),
  };
}
