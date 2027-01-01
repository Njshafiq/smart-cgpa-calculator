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
  mergeBrowserOcrResults,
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
  setParameters: (params: Record<string, string>) => Promise<unknown>;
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

export interface BrowserOcrVariant {
  blob: Blob;
  /** Tesseract page segmentation mode for this variant. */
  psm: string;
  label: string;
}

function canvasToBlob(canvas: HTMLCanvasElement): Promise<Blob | null> {
  return new Promise((resolve) => canvas.toBlob(resolve, 'image/png'));
}

/**
 * Prepare OCR variants for one image.
 *
 * Measured on real Anna result screenshots (2027-01-01): a single
 * full-screenshot pass extracted only 16/53 ECE rows — the table is a
 * small cyan rectangle inside a tall phone screenshot, so its text is
 * tiny at full-frame scale and Tesseract's auto layout splits columns.
 * Cropping to the cyan result band, upscaling to 1600px wide and
 * forcing PSM 6 (uniform block) read nearly every code; a threshold
 * variant additionally recovers lone-O grades the contrast variant
 * garbles. Passes merge by subject code, so each variant only needs
 * to win the rows it reads best. Non-Anna images (printed marksheet
 * photo, college format) have no cyan band and use the full frame.
 */
export async function preprocessForBrowserOcr(file: File): Promise<BrowserOcrVariant[]> {
  try {
    const bitmap = await createImageBitmap(file);
    const { width: srcW, height: srcH } = bitmap;

    const drawScaled = (
      sx: number, sy: number, sw: number, sh: number, targetW: number,
    ): HTMLCanvasElement | null => {
      const scale = targetW / sw;
      const canvas = document.createElement('canvas');
      canvas.width = Math.max(1, Math.round(sw * scale));
      canvas.height = Math.max(1, Math.round(sh * scale));
      const ctx = canvas.getContext('2d', { willReadFrequently: true });
      if (!ctx) return null;
      ctx.fillStyle = '#ffffff';
      ctx.fillRect(0, 0, canvas.width, canvas.height);
      ctx.imageSmoothingEnabled = true;
      ctx.imageSmoothingQuality = 'high';
      ctx.drawImage(bitmap, sx, sy, sw, sh, 0, 0, canvas.width, canvas.height);
      return canvas;
    };

    const grayscaleVariant = async (
      canvas: HTMLCanvasElement | null,
      mode: 'contrast' | 'threshold',
    ): Promise<Blob | null> => {
      if (!canvas) return null;
      const ctx = canvas.getContext('2d', { willReadFrequently: true });
      if (!ctx) return canvasToBlob(canvas);
      const imageData = ctx.getImageData(0, 0, canvas.width, canvas.height);
      const px = imageData.data;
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
        const v =
          mode === 'threshold'
            ? lum > 170
              ? 255
              : 0
            : Math.max(0, Math.min(255, ((lum - min) / range) * 255));
        px[i] = v;
        px[i + 1] = v;
        px[i + 2] = v;
        px[i + 3] = 255;
      }
      ctx.putImageData(imageData, 0, 0);
      return canvasToBlob(canvas);
    };

    const variants: BrowserOcrVariant[] = [];

    // Cyan result-band detection on a downscaled probe canvas.
    const probeScale = Math.min(1, 360 / srcW);
    const probe = drawScaled(0, 0, srcW, srcH, Math.round(srcW * probeScale));
    let band: { y0: number; y1: number } | null = null;
    if (probe) {
      const ctx = probe.getContext('2d', { willReadFrequently: true });
      if (ctx) {
        const { data, width: pw, height: ph } = ctx.getImageData(0, 0, probe.width, probe.height);
        let first = -1;
        let last = -1;
        for (let y = 0; y < ph; y++) {
          let cyan = 0;
          for (let x = 0; x < pw; x += 2) {
            const i = (y * pw + x) * 4;
            const r = data[i];
            const g = data[i + 1];
            const b = data[i + 2];
            if (g > 100 && b > 100 && r < g - 25 && Math.abs(g - b) < 60) cyan++;
          }
          if (cyan > pw * 0.18) {
            if (first < 0) first = y;
            last = y;
          }
        }
        // Only crop when the band is a real table region, not the
        // whole image (already-cropped screenshots) or a sliver.
        if (first >= 0 && last > first) {
          const y0 = Math.max(0, Math.round(first / probeScale) - 4);
          const y1 = Math.min(srcH, Math.round((last + 1) / probeScale) + 4);
          if (y1 - y0 > srcH * 0.15) band = { y0, y1 };
        }
      }
    }

    if (band) {
      const cropH = band.y1 - band.y0;
      // PSM 6 first (uniform block keeps table rows intact); PSM 3 on
      // the same crop rescues sheets where PSM 6 collapses (measured
      // sem-4 screenshot: PSM 6 garbage, PSM 3 clean).
      const contrast = await grayscaleVariant(
        drawScaled(0, band.y0, srcW, cropH, 1600),
        'contrast',
      );
      if (contrast) {
        variants.push({ blob: contrast, psm: '6', label: 'table-crop' });
        variants.push({ blob: contrast, psm: '3', label: 'table-crop-auto' });
      }
      const threshold = await grayscaleVariant(
        drawScaled(0, band.y0, srcW, cropH, 1600),
        'threshold',
      );
      if (threshold) variants.push({ blob: threshold, psm: '6', label: 'table-threshold' });
    }

    // Full frame: printed marksheets, college-format results, and the
    // department/regulation heading the crop may cut off.
    const longest = Math.max(srcW, srcH);
    let fullScale = 1;
    if (longest > BROWSER_OCR_MAX_LONGEST_SIDE) {
      fullScale = BROWSER_OCR_MAX_LONGEST_SIDE / longest;
    } else if (srcW < BROWSER_OCR_UPSCALE_BELOW_WIDTH) {
      fullScale = Math.min(2, BROWSER_OCR_UPSCALE_BELOW_WIDTH / srcW);
    }
    const full = await grayscaleVariant(
      drawScaled(0, 0, srcW, srcH, Math.round(srcW * fullScale)),
      'contrast',
    );
    if (full) variants.push({ blob: full, psm: '3', label: 'full-frame' });
    if (!band) {
      // College-format / printed sheets: a larger PSM 6 pass reads
      // small table text the auto layout drops.
      const fullLarge = await grayscaleVariant(
        drawScaled(0, 0, srcW, srcH, 1600),
        'contrast',
      );
      if (fullLarge) variants.push({ blob: fullLarge, psm: '6', label: 'full-frame-large' });
    }

    bitmap.close?.();
    return variants.length > 0 ? variants : [{ blob: file, psm: '3', label: 'original' }];
  } catch {
    return [{ blob: file, psm: '3', label: 'original' }];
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
  const variants = await preprocessForBrowserOcr(file);
  const worker = await getWorker(onProgress);

  let cancelled = false;
  cancelCurrent = () => {
    cancelled = true;
    workerPromise = null;
    void worker.terminate().catch(() => {});
  };

  try {
    const results: BrowserOcrParseResult[] = [];
    for (let i = 0; i < variants.length; i++) {
      if (cancelled) throw new BrowserOcrCancelledError();
      if (performance.now() - startedAt > BROWSER_OCR_TIMEOUT_MS) {
        if (results.length === 0) {
          workerPromise = null;
          void worker.terminate().catch(() => {});
          throw new Error('Phone OCR took too long — server check needed.');
        }
        break;
      }
      const variant = variants[i];
      onProgress?.({
        status: `reading ${variant.label}`,
        progress: i / variants.length,
      });
      await worker.setParameters({ tessedit_pageseg_mode: variant.psm });
      const outcome = await worker.recognize(variant.blob);
      if (cancelled) throw new BrowserOcrCancelledError();
      results.push(
        parseBrowserOcrText(outcome.data.text, {
          meanConfidence: outcome.data.confidence,
          words: outcome.data.words,
        }),
      );
      // A table crop that already read a full sheet cleanly does not
      // need the remaining passes burning battery.
      const mergedSoFar = mergeBrowserOcrResults(results);
      if (
        variant.label === 'table-crop' &&
        mergedSoFar.subjects.length >= 8 &&
        (mergedSoFar.meanConfidence ?? 0) >= 85
      ) {
        // Still run threshold pass: it recovers O grades. Only skip
        // the full-frame pass, which adds headings, not rows, here.
        const rest = variants.slice(i + 1).filter((v) => v.label !== 'full-frame');
        variants.splice(i + 1, variants.length, ...rest);
      }
    }
    const result = mergeBrowserOcrResults(results);
    return {
      result,
      decision: decideBrowserOcrRoute(result),
      elapsedMs: Math.round(performance.now() - startedAt),
    };
  } finally {
    cancelCurrent = null;
  }
}
