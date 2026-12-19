/**
 * Centralized API URL Configuration
 *
 * In local development: VITE_API_BASE_URL is typically empty, using the Vite dev server proxy.
 * In production (e.g. Vercel): VITE_API_BASE_URL is set to the deployed Render backend URL
 * (e.g. https://smart-cgpa-backend.onrender.com).
 */
export const API_BASE_URL: string = (import.meta.env?.VITE_API_BASE_URL || '').replace(/\/+$/, '');

export function apiUrl(endpoint: string): string {
  const path = endpoint.startsWith('/') ? endpoint : `/${endpoint}`;
  return API_BASE_URL ? `${API_BASE_URL}${path}` : path;
}

/**
 * Render free-tier wake-up handling.
 *
 * A sleeping/crashed backend answers with 502/503/504 from Render's edge
 * (e.g. `x-render-routing: hibernate-wake-error`) or the fetch fails outright
 * while the instance boots, which can take ~50s+. For the read-only guest
 * extraction endpoint it is safe to retry automatically with backoff: the
 * request either never reached the app (edge 503) or, if it did, parsing is
 * ephemeral and creates no persisted record, so a duplicate parse is harmless.
 *
 * The authenticated /api/marksheet/upload endpoint is deliberately NOT
 * auto-retried by callers: a 502/504/network drop can happen after the server
 * stored the upload, and blindly re-POSTing could create duplicate upload
 * records. Callers show a clear wake message plus a manual Retry button.
 */
export const WAKE_RETRYABLE_STATUSES: ReadonlySet<number> = new Set([502, 503, 504]);

/** Backoff delays (ms) between wake retries; total wait ~75s plus request time. */
export const WAKE_RETRY_DELAYS_MS: readonly number[] = [2000, 4000, 7000, 10000, 14000, 18000, 20000];

export const SERVER_WAKING_MESSAGE = 'Server is waking up — retrying…';

export function isWakeRetryableStatus(status: number): boolean {
  return WAKE_RETRYABLE_STATUSES.has(status);
}

/** True for failures that look like the backend is asleep/unreachable, not a real API error. */
export function isServerWakeFailure(status: number | null, error?: unknown): boolean {
  if (status !== null) return isWakeRetryableStatus(status);
  // A parse timeout is not a wake failure: the request already waited the
  // full timeout, so it must surface immediately (see fetchWithTimeout)
  // instead of being retried as if the server were merely waking.
  if (isParseTimeoutError(error)) return false;
  // fetch() rejects with TypeError on network failure (DNS, connection reset,
  // CORS-less edge drop) — indistinguishable from a waking instance.
  return error instanceof TypeError;
}

/**
 * Marksheet parse timeout.
 *
 * Without a client-side timeout, a hanging parse request (backend stuck in
 * OCR/Vision, or Render holding the connection) spins forever until the
 * browser or Render kills it, then surfaces as a generic failure. Each
 * individual parse attempt is therefore aborted after ~90s and reported
 * with a clear, actionable message.
 *
 * Interaction with wake retry: wake retries exist for *fast* 502/503/504
 * responses (or network drops) while a free-tier instance boots. A single
 * attempt that hangs for the full 90s is a different failure — the server
 * accepted the request but parsing is not finishing — so a timeout is never
 * wake-retried (fetchWithWakeRetry rethrows it immediately, and
 * isServerWakeFailure excludes it). Fast wake failures still retry as
 * before, and each retry attempt gets its own fresh 90s budget.
 */
export const PARSE_TIMEOUT_MS = 90_000;

export const PARSE_TIMEOUT_MESSAGE =
  'Parsing is taking too long (over 90 seconds) — the server may be busy or still waking, ' +
  'or the image is hard to read. Please tap Retry, ideally with a smaller, clearer image (or a PDF).';

export class ParseTimeoutError extends Error {
  readonly timeoutMs: number;

  constructor(timeoutMs: number = PARSE_TIMEOUT_MS) {
    const seconds = Math.round(timeoutMs / 1000);
    super(
      timeoutMs === PARSE_TIMEOUT_MS
        ? PARSE_TIMEOUT_MESSAGE
        : `Parsing is taking too long${seconds >= 1 ? ` (over ${seconds} seconds)` : ''} — the server may be busy or still waking, ` +
            'or the image is hard to read. Please tap Retry, ideally with a smaller, clearer image (or a PDF).',
    );
    this.name = 'ParseTimeoutError';
    this.timeoutMs = timeoutMs;
  }
}

export function isParseTimeoutError(error: unknown): error is ParseTimeoutError {
  return (
    error instanceof ParseTimeoutError ||
    (error instanceof Error && error.name === 'ParseTimeoutError')
  );
}

export interface FetchWithTimeoutOptions {
  /** Per-attempt timeout in ms. Defaults to PARSE_TIMEOUT_MS (~90s). */
  timeoutMs?: number;
  /** Injectable for tests. */
  fetchImpl?: typeof fetch;
}

/**
 * fetch() with an AbortController timeout, for marksheet parse requests.
 *
 * On timeout the underlying request is aborted and a ParseTimeoutError
 * (with the clear PARSE_TIMEOUT_MESSAGE) is thrown. Any other outcome —
 * response (including 502/503/504), network TypeError, or an abort via a
 * caller-supplied signal — passes through unchanged so existing wake-retry
 * and error handling keep working.
 */
export async function fetchWithTimeout(
  input: RequestInfo | URL,
  init: RequestInit = {},
  options: FetchWithTimeoutOptions = {},
): Promise<Response> {
  const timeoutMs =
    options.timeoutMs !== undefined && Number.isFinite(options.timeoutMs) && options.timeoutMs > 0
      ? options.timeoutMs
      : PARSE_TIMEOUT_MS;
  const fetchImpl = options.fetchImpl ?? fetch;

  const controller = new AbortController();
  const externalSignal = init.signal ?? undefined;
  if (externalSignal?.aborted) {
    throw externalSignal.reason ?? new DOMException('The operation was aborted.', 'AbortError');
  }
  const onExternalAbort = () => controller.abort(externalSignal?.reason);
  externalSignal?.addEventListener('abort', onExternalAbort, { once: true });

  const timeoutError = new ParseTimeoutError(timeoutMs);
  let timedOut = false;
  let timer: ReturnType<typeof setTimeout> | undefined;
  // Race as well as abort: abort cancels the real network request, and the
  // race guarantees the timeout surfaces even if a fetch implementation is
  // slow to honour the abort signal.
  const timeoutPromise = new Promise<never>((_resolve, reject) => {
    timer = setTimeout(() => {
      timedOut = true;
      controller.abort();
      reject(timeoutError);
    }, timeoutMs);
  });

  try {
    return await Promise.race([fetchImpl(input, { ...init, signal: controller.signal }), timeoutPromise]);
  } catch (err) {
    // The abort above can make fetch reject with AbortError a microtask
    // before the timeout rejection lands; normalise either to the clear
    // timeout error.
    if (timedOut) throw timeoutError;
    throw err;
  } finally {
    if (timer !== undefined) clearTimeout(timer);
    externalSignal?.removeEventListener('abort', onExternalAbort);
  }
}

export interface WakeRetryOptions {
  delaysMs?: readonly number[];
  /** Injectable for tests. */
  sleep?: (ms: number) => Promise<void>;
  /** Called before each retry wait, e.g. to show "Server is waking up — retrying…". */
  onRetry?: (info: { attempt: number; maxAttempts: number; delayMs: number; lastStatus: number | null }) => void;
}

const defaultSleep = (ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms));

/**
 * Runs `attempt` (a fresh fetch each time — callers must rebuild FormData per
 * attempt) retrying only on wake-style failures (502/503/504 or network
 * TypeError). Any other response/error is returned/thrown immediately —
 * including a ParseTimeoutError from fetchWithTimeout: an attempt that
 * already hung for the full parse timeout must surface its clear message,
 * not start another round of wake retries.
 * After the last delay the final response is returned (or final network
 * error rethrown) so callers can show a clear error with manual Retry.
 */
export async function fetchWithWakeRetry(
  attempt: () => Promise<Response>,
  options: WakeRetryOptions = {},
): Promise<Response> {
  const delays = options.delaysMs ?? WAKE_RETRY_DELAYS_MS;
  const sleep = options.sleep ?? defaultSleep;

  for (let i = 0; ; i++) {
    let res: Response;
    try {
      res = await attempt();
    } catch (err) {
      if (isParseTimeoutError(err) || !isServerWakeFailure(null, err) || i >= delays.length) {
        throw err;
      }
      options.onRetry?.({ attempt: i + 1, maxAttempts: delays.length + 1, delayMs: delays[i], lastStatus: null });
      await sleep(delays[i]);
      continue;
    }
    if (!isWakeRetryableStatus(res.status) || i >= delays.length) {
      return res;
    }
    options.onRetry?.({ attempt: i + 1, maxAttempts: delays.length + 1, delayMs: delays[i], lastStatus: res.status });
    await sleep(delays[i]);
  }
}

export function serverWakeFinalMessage(status: number | null): string {
  const detail = status !== null ? ` (server returned ${status})` : '';
  return `Server is still waking up or unreachable${detail}. Free-tier servers can take a minute to start — please tap Retry in a moment.`;
}
