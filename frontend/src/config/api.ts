/**
 * Centralized API URL Configuration
 *
 * In local development: VITE_API_BASE_URL is typically empty, using the Vite dev server proxy.
 * In production (e.g. Vercel): VITE_API_BASE_URL is set to the deployed Render backend URL
 * (e.g. https://smart-cgpa-backend.onrender.com).
 */
const envApiBaseUrl = (import.meta.env?.VITE_API_BASE_URL || '').replace(/\/+$/, '');
// Vercel Preview deployments do not inherit the Production-scoped
// VITE_API_BASE_URL, so apiUrl() would POST to the preview's own static
// host (SPA rewrite) and Vercel answers 405. On any *.vercel.app host with
// no env override, talk to the production Render backend directly; the
// backend CORS config allows this project's preview origins.
const isVercelHost = typeof window !== 'undefined' && window.location.hostname.endsWith('.vercel.app');
export const API_BASE_URL: string = envApiBaseUrl || (isVercelHost ? 'https://smart-cgpa-backend.onrender.com' : '');

export function apiUrl(endpoint: string): string {
  const path = endpoint.startsWith('/') ? endpoint : `/${endpoint}`;
  return API_BASE_URL ? `${API_BASE_URL}${path}` : path;
}

/**
 * Stable per-browser client id, sent as X-Client-Id on marksheet parse/upload
 * requests so the backend can apply fair-use / admission limits per client
 * (guests have no account to key on). It is a random UUID persisted in
 * localStorage — not derived from any personal data — and stays the same
 * across visits and retries until site data is cleared.
 */
export const CLIENT_ID_STORAGE_KEY = 'smart_cgpa_client_id';
export const CLIENT_ID_HEADER = 'X-Client-Id';

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** Minimal storage shape, injectable for tests. */
export interface ClientIdStorage {
  getItem(key: string): string | null;
  setItem(key: string, value: string): void;
}

function generateClientId(): string {
  const cryptoObj = globalThis.crypto;
  if (cryptoObj && typeof cryptoObj.randomUUID === 'function') {
    return cryptoObj.randomUUID();
  }
  // Fallback for older browsers / non-secure contexts without randomUUID.
  const bytes = new Uint8Array(16);
  if (cryptoObj && typeof cryptoObj.getRandomValues === 'function') {
    cryptoObj.getRandomValues(bytes);
  } else {
    for (let i = 0; i < bytes.length; i++) bytes[i] = Math.floor(Math.random() * 256);
  }
  bytes[6] = (bytes[6] & 0x0f) | 0x40; // version 4
  bytes[8] = (bytes[8] & 0x3f) | 0x80; // variant 10xx
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('');
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

/**
 * In-memory fallback used only when localStorage is unavailable or throws
 * (private mode, storage disabled, non-browser test runs), so retries within
 * a session still present one stable id.
 */
let fallbackClientId: string | null = null;

export function getClientId(storage?: ClientIdStorage | null): string {
  const store =
    storage !== undefined
      ? storage
      : typeof localStorage !== 'undefined'
        ? localStorage
        : null;
  if (store) {
    try {
      const existing = store.getItem(CLIENT_ID_STORAGE_KEY);
      if (existing && UUID_PATTERN.test(existing.trim())) {
        return existing.trim();
      }
      const created = generateClientId();
      store.setItem(CLIENT_ID_STORAGE_KEY, created);
      return created;
    } catch {
      // Storage blocked/full — fall through to the in-memory id.
    }
  }
  fallbackClientId ??= generateClientId();
  return fallbackClientId;
}

/** Headers carrying the stable client id, ready to spread into a fetch init. */
export function clientIdHeaders(storage?: ClientIdStorage | null): Record<string, string> {
  return { [CLIENT_ID_HEADER]: getClientId(storage) };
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
 * wake-retried by callers: a 502/504/network drop can happen after the server
 * stored the upload, and blindly re-POSTing could create duplicate upload
 * records. Callers show a clear wake message plus a manual Retry button.
 * The one safe exception for upload is a busy/429 rejection (see
 * fetchWithBusyRetry below): admission happens before any upload is stored,
 * so re-POSTing after an explicit busy signal cannot duplicate a record.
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
 * individual parse attempt is therefore aborted after ~120s and reported
 * with a clear, actionable message.
 *
 * Interaction with wake retry: wake retries exist for *fast* 502/503/504
 * responses (or network drops) while a free-tier instance boots. A single
 * attempt that hangs for the full 120s is a different failure — the server
 * accepted the request but parsing is not finishing — so a timeout is never
 * wake-retried (fetchWithWakeRetry rethrows it immediately, and
 * isServerWakeFailure excludes it). Fast wake failures still retry as
 * before, and each retry attempt gets its own fresh 120s budget.
 */
export const PARSE_TIMEOUT_MS = 120_000;

export const PARSE_TIMEOUT_MESSAGE =
  'Parsing is taking too long (over 120 seconds) — the server may be busy or still waking, ' +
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
  /** Per-attempt timeout in ms. Defaults to PARSE_TIMEOUT_MS (~120s). */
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

export interface WakeRetryInfo {
  attempt: number;
  maxAttempts: number;
  delayMs: number;
  lastStatus: number | null;
}

export interface WakeRetryOptions {
  delaysMs?: readonly number[];
  /** Injectable for tests. */
  sleep?: (ms: number) => Promise<void>;
  /** Called before each retry wait, e.g. to show "Server is waking up — retrying…". */
  onRetry?: (info: WakeRetryInfo) => void;
}

const defaultSleep = (ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms));

/**
 * Busy / rate-limit auto-retry.
 *
 * When extraction capacity is full the backend rejects at admission — before
 * storing any upload — either as HTTP 429 (optionally with Retry-After) or
 * as an HTTP 200 partial result with timedOut=true and an extractionWarnings
 * entry containing "Server is busy". Because nothing was stored or parsed,
 * re-POSTing is safe for BOTH the guest parse and the authenticated upload
 * (unlike a 502/503/network drop on upload, which may follow a stored
 * record and must never be auto-retried). After ~5 jittered retries the
 * final busy/429 response is returned unconsumed so the caller can show a
 * clear busy message with a manual Retry button.
 */
export const SERVER_BUSY_MESSAGE = 'Server busy — retrying…';

/** Base backoff delays (ms) between busy retries: at most 5 retries. */
export const BUSY_RETRY_DELAYS_MS: readonly number[] = [2000, 4000, 8000, 12000, 18000];

/** Hard cap on any single busy-retry wait, including a server Retry-After. */
export const BUSY_RETRY_MAX_DELAY_MS = 30_000;

export type BusyRetryReason = 'rate-limited' | 'server-busy';

export interface BusyRetryInfo {
  attempt: number;
  maxAttempts: number;
  delayMs: number;
  lastStatus: number;
  reason: BusyRetryReason;
}

export interface BusyRetryOptions {
  delaysMs?: readonly number[];
  /** Injectable for tests. */
  sleep?: (ms: number) => Promise<void>;
  /** Injectable for tests; returns [0, 1) like Math.random. */
  random?: () => number;
  /** Injectable for tests; used to resolve an HTTP-date Retry-After. */
  now?: () => number;
  /** Called before each retry wait, e.g. to show "Server busy — retrying…". */
  onRetry?: (info: BusyRetryInfo) => void;
}

/**
 * True for the backend's busy partial: timedOut with a "Server is busy"
 * warning and no subjects extracted. A partial that did extract subjects is
 * usable and must not be discarded for a retry, and a plain parse-timeout
 * partial (different warning) is not a busy rejection.
 */
export function isBusyPartialResult(data: unknown): boolean {
  if (!data || typeof data !== 'object') return false;
  const result = data as {
    timedOut?: unknown;
    extractionWarnings?: unknown;
    subjects?: unknown;
  };
  if (result.timedOut !== true) return false;
  if (Array.isArray(result.subjects) && result.subjects.length > 0) return false;
  if (!Array.isArray(result.extractionWarnings)) return false;
  return result.extractionWarnings.some(
    (warning) => typeof warning === 'string' && /server is busy/i.test(warning),
  );
}

/**
 * Peeks at a 200 response to detect a busy partial without consuming the
 * caller's body: the JSON is read from a clone, so the returned response
 * stays readable whether it is retried, exhausted, or passed through.
 * Anything unparseable (or a body that cannot be cloned) is not busy.
 */
export async function isBusyPartialResponse(res: Response): Promise<boolean> {
  if (res.status !== 200 || typeof res.clone !== 'function') return false;
  try {
    return isBusyPartialResult(await res.clone().json());
  } catch {
    return false;
  }
}

/** Parses a Retry-After header (delta-seconds or HTTP-date) into ms, or null. */
export function parseRetryAfterMs(
  headerValue: string | null | undefined,
  nowMs: number = Date.now(),
): number | null {
  if (!headerValue) return null;
  const value = headerValue.trim();
  if (/^\d+$/.test(value)) return Number(value) * 1000;
  const dateMs = Date.parse(value);
  if (!Number.isNaN(dateMs)) return Math.max(0, dateMs - nowMs);
  return null;
}

/**
 * Wait before the next busy retry. A server Retry-After is honoured (never
 * retry sooner) with a little jitter on top so queued clients do not all
 * return in the same instant; without one, the base delay is jittered
 * ±25%. Either way the wait is capped at BUSY_RETRY_MAX_DELAY_MS so a huge
 * Retry-After cannot park the uploader indefinitely.
 */
export function busyRetryDelayMs(
  baseDelayMs: number,
  retryAfterMs: number | null = null,
  random: () => number = Math.random,
): number {
  const jitterUnit = Math.min(Math.max(random(), 0), 1);
  const delay =
    retryAfterMs !== null && Number.isFinite(retryAfterMs)
      ? Math.max(0, retryAfterMs) + jitterUnit * 1000
      : Math.max(0, baseDelayMs) * (0.75 + jitterUnit * 0.5);
  return Math.min(Math.round(delay), BUSY_RETRY_MAX_DELAY_MS);
}

export function serverBusyFinalMessage(status: number | null): string {
  const detail = status === 429 ? ' (too many requests right now)' : '';
  return `Server is busy${detail} — your file was not processed yet. Please tap Retry in a moment.`;
}

/** "about 30 seconds" / "about 2 minutes" for a Retry-After wait, or null. */
export function retryAfterGuidance(retryAfterMs: number | null | undefined): string | null {
  if (retryAfterMs === null || retryAfterMs === undefined || !Number.isFinite(retryAfterMs) || retryAfterMs <= 0) {
    return null;
  }
  const seconds = Math.ceil(retryAfterMs / 1000);
  if (seconds < 90) return `about ${seconds} second${seconds === 1 ? '' : 's'}`;
  const minutes = Math.ceil(seconds / 60);
  return `about ${minutes} minute${minutes === 1 ? '' : 's'}`;
}

/**
 * Friendly rate-limit (429) message in simple words: the server's own
 * message when it sent one, plus when to retry (Retry-After when exposed).
 * Never a raw status code.
 */
export function friendlyRateLimitMessage(
  serverMessage?: string | null,
  retryAfterMs?: number | null,
  fallback = 'Too many requests right now — the server needs a short break.'
): string {
  const base = serverMessage?.trim() ? serverMessage.trim() : fallback;
  const wait = retryAfterGuidance(retryAfterMs);
  return wait
    ? `${base} Please wait ${wait} and try again.`
    : `${base} Please wait a little and try again.`;
}

/** Reads a 429 response (server message + Retry-After) into a friendly message. */
export async function rateLimitMessageFromResponse(res: Response): Promise<string> {
  let serverMessage: string | null = null;
  try {
    const err = await res.clone().json();
    serverMessage = err?.detail || err?.message || null;
  } catch {
    serverMessage = null;
  }
  const retryAfterMs = parseRetryAfterMs(res.headers?.get?.('Retry-After'));
  return friendlyRateLimitMessage(serverMessage, retryAfterMs);
}

interface RetryPlan {
  /** Wake-retry delays, or null when wake failures must not be retried. */
  wakeDelaysMs: readonly number[] | null;
  /** Busy-retry delays, or null when busy/429 must not be retried. */
  busyDelaysMs: readonly number[] | null;
  sleep: (ms: number) => Promise<void>;
  random: () => number;
  now: () => number;
  onWakeRetry?: (info: WakeRetryInfo) => void;
  onBusyRetry?: (info: BusyRetryInfo) => void;
}

/**
 * Single retry loop behind the wake/busy wrappers, so a request that is
 * both wake- and busy-retryable (guest parse) shares one loop with a
 * separate budget per failure kind instead of nested loops multiplying
 * attempts. Exhausting either budget returns/throws that failure at once.
 * Errors are only ever wake-retried (network TypeError); a
 * ParseTimeoutError always surfaces immediately.
 */
async function fetchWithRetryPlan(
  attempt: () => Promise<Response>,
  plan: RetryPlan,
): Promise<Response> {
  let wakeRetriesUsed = 0;
  let busyRetriesUsed = 0;

  for (;;) {
    let res: Response;
    try {
      res = await attempt();
    } catch (err) {
      const wakeDelays = plan.wakeDelaysMs;
      if (
        wakeDelays === null ||
        isParseTimeoutError(err) ||
        !isServerWakeFailure(null, err) ||
        wakeRetriesUsed >= wakeDelays.length
      ) {
        throw err;
      }
      const delayMs = wakeDelays[wakeRetriesUsed];
      plan.onWakeRetry?.({
        attempt: wakeRetriesUsed + 1,
        maxAttempts: wakeDelays.length + 1,
        delayMs,
        lastStatus: null,
      });
      wakeRetriesUsed++;
      await plan.sleep(delayMs);
      continue;
    }

    if (isWakeRetryableStatus(res.status)) {
      const wakeDelays = plan.wakeDelaysMs;
      if (wakeDelays === null || wakeRetriesUsed >= wakeDelays.length) {
        return res;
      }
      const delayMs = wakeDelays[wakeRetriesUsed];
      plan.onWakeRetry?.({
        attempt: wakeRetriesUsed + 1,
        maxAttempts: wakeDelays.length + 1,
        delayMs,
        lastStatus: res.status,
      });
      wakeRetriesUsed++;
      await plan.sleep(delayMs);
      continue;
    }

    const busyDelays = plan.busyDelaysMs;
    if (busyDelays === null) {
      return res;
    }
    const busyReason: BusyRetryReason | null =
      res.status === 429
        ? 'rate-limited'
        : (await isBusyPartialResponse(res))
          ? 'server-busy'
          : null;
    if (busyReason === null || busyRetriesUsed >= busyDelays.length) {
      return res;
    }
    const retryAfterMs = parseRetryAfterMs(res.headers?.get?.('Retry-After'), plan.now());
    const delayMs = busyRetryDelayMs(busyDelays[busyRetriesUsed], retryAfterMs, plan.random);
    plan.onBusyRetry?.({
      attempt: busyRetriesUsed + 1,
      maxAttempts: busyDelays.length + 1,
      delayMs,
      lastStatus: res.status,
      reason: busyReason,
    });
    busyRetriesUsed++;
    // Release the rejected response's connection before waiting; its body
    // (peeked via clone for a busy partial) is not needed by the caller.
    try {
      void res.body?.cancel?.().catch(() => {});
    } catch {
      // A body that cannot be cancelled is simply left for GC.
    }
    await plan.sleep(delayMs);
  }
}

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
export function fetchWithWakeRetry(
  attempt: () => Promise<Response>,
  options: WakeRetryOptions = {},
): Promise<Response> {
  return fetchWithRetryPlan(attempt, {
    wakeDelaysMs: options.delaysMs ?? WAKE_RETRY_DELAYS_MS,
    busyDelaysMs: null,
    sleep: options.sleep ?? defaultSleep,
    random: Math.random,
    now: Date.now,
    onWakeRetry: options.onRetry,
  });
}

/**
 * Runs `attempt` retrying only on an explicit busy rejection — HTTP 429 or
 * the 200 busy partial — with jittered backoff honouring a capped
 * Retry-After. Safe for the authenticated upload as well as guest parse:
 * admission precedes storage, so no upload record exists to duplicate.
 * Wake failures (502/503/504), network drops and parse timeouts are NOT
 * retried here; they return/throw immediately for the caller's existing
 * wake/timeout handling. After the last delay the final busy/429 response
 * is returned with its body still readable.
 */
export function fetchWithBusyRetry(
  attempt: () => Promise<Response>,
  options: BusyRetryOptions = {},
): Promise<Response> {
  return fetchWithRetryPlan(attempt, {
    wakeDelaysMs: null,
    busyDelaysMs: options.delaysMs ?? BUSY_RETRY_DELAYS_MS,
    sleep: options.sleep ?? defaultSleep,
    random: options.random ?? Math.random,
    now: options.now ?? Date.now,
    onBusyRetry: options.onRetry,
  });
}

export interface WakeAndBusyRetryOptions {
  wakeDelaysMs?: readonly number[];
  busyDelaysMs?: readonly number[];
  /** Injectable for tests. */
  sleep?: (ms: number) => Promise<void>;
  /** Injectable for tests; returns [0, 1) like Math.random. */
  random?: () => number;
  /** Injectable for tests; used to resolve an HTTP-date Retry-After. */
  now?: () => number;
  onWakeRetry?: (info: WakeRetryInfo) => void;
  onBusyRetry?: (info: BusyRetryInfo) => void;
}

/**
 * Wake + busy retry in one loop, for the ephemeral guest parse: 502/503/504
 * and network drops draw on the wake budget, 429/busy partials on the busy
 * budget, and neither multiplies the other.
 */
export function fetchWithWakeAndBusyRetry(
  attempt: () => Promise<Response>,
  options: WakeAndBusyRetryOptions = {},
): Promise<Response> {
  return fetchWithRetryPlan(attempt, {
    wakeDelaysMs: options.wakeDelaysMs ?? WAKE_RETRY_DELAYS_MS,
    busyDelaysMs: options.busyDelaysMs ?? BUSY_RETRY_DELAYS_MS,
    sleep: options.sleep ?? defaultSleep,
    random: options.random ?? Math.random,
    now: options.now ?? Date.now,
    onWakeRetry: options.onWakeRetry,
    onBusyRetry: options.onBusyRetry,
  });
}

export function serverWakeFinalMessage(status: number | null): string {
  const detail = status !== null ? ` (server returned ${status})` : '';
  return `Server is still waking up or unreachable${detail}. Free-tier servers can take a minute to start — please tap Retry in a moment.`;
}
