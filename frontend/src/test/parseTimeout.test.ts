import {
  fetchWithTimeout,
  fetchWithWakeRetry,
  isParseTimeoutError,
  isServerWakeFailure,
  ParseTimeoutError,
  PARSE_TIMEOUT_MESSAGE,
  PARSE_TIMEOUT_MS,
} from '../config/api';
import { shouldRejectExtractionResult } from '../utils/extractionResult';

console.log('--- Running Marksheet Parse Timeout Tests ---');

let passedTests = 0;
function assert(condition: boolean, message: string) {
  if (!condition) throw new Error(`Assertion failed: ${message}`);
  passedTests++;
}

const fakeResponse = (status: number) => ({ status, ok: status >= 200 && status < 300 }) as Response;
const noSleep = async (_ms: number) => {};
const asFetch = (impl: (input: any, init?: any) => Promise<Response>) => impl as unknown as typeof fetch;

/** A fetch that never answers but, like real fetch, rejects when aborted. */
const hangingFetch = (onSignal?: (signal: AbortSignal) => void) =>
  asFetch(
    (_input, init) =>
      new Promise<Response>((_resolve, reject) => {
        const signal = init?.signal as AbortSignal;
        onSignal?.(signal);
        signal.addEventListener('abort', () =>
          reject(new DOMException('The operation was aborted.', 'AbortError')),
        );
      }),
  );

async function main() {
  // Default budget and clear, actionable message
  assert(PARSE_TIMEOUT_MS === 120_000, 'default parse timeout is ~120s');
  assert(
    PARSE_TIMEOUT_MESSAGE.includes('taking too long') &&
      PARSE_TIMEOUT_MESSAGE.includes('120 seconds') &&
      PARSE_TIMEOUT_MESSAGE.includes('Retry') &&
      PARSE_TIMEOUT_MESSAGE.includes('smaller, clearer image'),
    'timeout message is clear and suggests Retry with a smaller/clearer image',
  );
  const defaultError = new ParseTimeoutError();
  assert(
    defaultError instanceof Error &&
      defaultError.name === 'ParseTimeoutError' &&
      defaultError.message === PARSE_TIMEOUT_MESSAGE &&
      defaultError.timeoutMs === PARSE_TIMEOUT_MS,
    'ParseTimeoutError carries the clear message and timeout',
  );
  assert(isParseTimeoutError(defaultError), 'isParseTimeoutError recognises ParseTimeoutError');
  assert(!isParseTimeoutError(new TypeError('Failed to fetch')), 'network TypeError is not a timeout');
  assert(!isServerWakeFailure(null, defaultError), 'a parse timeout is not a wake failure');

  // Fast success passes through, init preserved, abort signal supplied
  {
    let seenInit: any;
    const res = await fetchWithTimeout(
      '/api/marksheet/parse-guest',
      { method: 'POST', body: 'form-data' },
      {
        timeoutMs: 1_000,
        fetchImpl: asFetch(async (_input, init) => {
          seenInit = init;
          return fakeResponse(200);
        }),
      },
    );
    assert(res.status === 200, 'fast response passes through');
    assert(
      seenInit.method === 'POST' && seenInit.body === 'form-data' && seenInit.signal instanceof AbortSignal,
      'init is preserved and an AbortSignal is supplied',
    );
  }

  // Hanging request times out with the clear error and aborts the fetch
  {
    let signal: AbortSignal | undefined;
    let caught: unknown;
    const started = Date.now();
    try {
      await fetchWithTimeout(
        '/api/marksheet/parse-guest',
        { method: 'POST' },
        { timeoutMs: 20, fetchImpl: hangingFetch((s) => (signal = s)) },
      );
    } catch (err) {
      caught = err;
    }
    assert(isParseTimeoutError(caught), 'hanging parse throws ParseTimeoutError, not AbortError');
    assert(
      (caught as ParseTimeoutError).message.includes('smaller, clearer image'),
      'thrown timeout carries the smaller/clearer-image advice',
    );
    assert(signal?.aborted === true, 'underlying fetch is aborted on timeout');
    assert(Date.now() - started < 1_000, 'timeout fires at the injected budget, not eventually');
  }

  // Even a fetch that ignores the abort signal cannot spin forever
  {
    let caught: unknown;
    try {
      await fetchWithTimeout(
        '/api/marksheet/upload',
        { method: 'POST' },
        { timeoutMs: 20, fetchImpl: asFetch(() => new Promise<Response>(() => {})) },
      );
    } catch (err) {
      caught = err;
    }
    assert(isParseTimeoutError(caught), 'signal-ignoring hanging fetch still times out');
  }

  // Non-timeout outcomes pass through unchanged for wake-retry / API errors
  {
    let caught: unknown;
    try {
      await fetchWithTimeout('/x', {}, {
        timeoutMs: 1_000,
        fetchImpl: asFetch(async () => {
          throw new TypeError('Failed to fetch');
        }),
      });
    } catch (err) {
      caught = err;
    }
    assert(
      caught instanceof TypeError && !isParseTimeoutError(caught) && isServerWakeFailure(null, caught),
      'network TypeError passes through as a wake failure',
    );

    const res = await fetchWithTimeout('/x', {}, {
      timeoutMs: 1_000,
      fetchImpl: asFetch(async () => fakeResponse(503)),
    });
    assert(res.status === 503, '503 response passes through for wake-retry handling');
  }

  // Caller-supplied signal abort is not misreported as a parse timeout
  {
    const caller = new AbortController();
    const promise = fetchWithTimeout(
      '/x',
      { signal: caller.signal },
      { timeoutMs: 5_000, fetchImpl: hangingFetch() },
    );
    caller.abort();
    let caught: unknown;
    try {
      await promise;
    } catch (err) {
      caught = err;
    }
    assert(
      caught instanceof Error && caught.name === 'AbortError' && !isParseTimeoutError(caught),
      'caller abort passes through as AbortError',
    );
  }

  // Integration: a single-attempt timeout does NOT trigger wake retries
  {
    let calls = 0;
    let retries = 0;
    let caught: unknown;
    try {
      await fetchWithWakeRetry(
        () => {
          calls++;
          return fetchWithTimeout('/api/marksheet/parse-guest', { method: 'POST' }, {
            timeoutMs: 20,
            fetchImpl: hangingFetch(),
          });
        },
        { delaysMs: [1, 1, 1], sleep: noSleep, onRetry: () => retries++ },
      );
    } catch (err) {
      caught = err;
    }
    assert(isParseTimeoutError(caught), 'wake-retry wrapper surfaces the timeout message');
    assert(calls === 1 && retries === 0, 'timeout is not wake-retried (one attempt, no retries)');
  }

  // Integration: fast wake failures still retry through the timeout helper
  {
    const statuses = [503, 503, 200];
    let calls = 0;
    const res = await fetchWithWakeRetry(
      () =>
        fetchWithTimeout('/api/marksheet/parse-guest', { method: 'POST' }, {
          timeoutMs: 1_000,
          fetchImpl: asFetch(async () => fakeResponse(statuses[calls++])),
        }),
      { delaysMs: [1, 1], sleep: noSleep },
    );
    assert(res.status === 200 && calls === 3, 'fast 503s still wake-retry to success');

    let networkCalls = 0;
    const res2 = await fetchWithWakeRetry(
      () =>
        fetchWithTimeout('/api/marksheet/parse-guest', { method: 'POST' }, {
          timeoutMs: 1_000,
          fetchImpl: asFetch(async () => {
            networkCalls++;
            if (networkCalls < 3) throw new TypeError('Failed to fetch');
            return fakeResponse(200);
          }),
        }),
      { delaysMs: [1, 1], sleep: noSleep },
    );
    assert(res2.status === 200 && networkCalls === 3, 'network drops still wake-retry to success');
  }

  // Integration: wake retries, then a hanging attempt times out and stops
  {
    let calls = 0;
    let caught: unknown;
    try {
      await fetchWithWakeRetry(
        () => {
          calls++;
          return fetchWithTimeout('/api/marksheet/parse-guest', { method: 'POST' }, {
            timeoutMs: 20,
            fetchImpl:
              calls === 1 ? asFetch(async () => fakeResponse(503)) : hangingFetch(),
          });
        },
        { delaysMs: [1, 1, 1], sleep: noSleep },
      );
    } catch (err) {
      caught = err;
    }
    assert(
      isParseTimeoutError(caught) && calls === 2,
      'after a wake retry, a hanging attempt times out and stops retrying',
    );
  }

  // Uploader gate: partial (timed-out) results reach review, junk is rejected
  assert(
    shouldRejectExtractionResult({ isAcademicDocument: false, subjects: [] }),
    'non-academic empty result is rejected',
  );
  assert(
    !shouldRejectExtractionResult({
      isAcademicDocument: true,
      subjects: [],
      needsManualReview: true,
      timedOut: true,
      extractionWarnings: ['Parsing timed out on the server.'],
    }),
    'timed-out partial result is NOT rejected (goes to manual review)',
  );
  assert(
    !shouldRejectExtractionResult({
      isAcademicDocument: false,
      subjects: [],
      timedOut: true,
    }),
    'timedOut alone exempts the gate',
  );
  assert(
    !shouldRejectExtractionResult({
      isAcademicDocument: false,
      subjects: [],
      needsManualReview: true,
    }),
    'needsManualReview alone exempts the gate',
  );
  assert(
    !shouldRejectExtractionResult({
      isAcademicDocument: false,
      subjects: [],
      extractionWarnings: ['Vision check skipped; please verify manually'],
    }),
    'extractionWarnings alone exempt the gate',
  );
  assert(
    !shouldRejectExtractionResult({ isAcademicDocument: false, subjects: [{ subjectCode: 'CS3351' }] }),
    'result with subjects is not rejected',
  );
  assert(
    !shouldRejectExtractionResult({ isAcademicDocument: true, subjects: [] }),
    'academic document with no subjects yet is not rejected',
  );

  console.log(`Parse timeout tests passed: ${passedTests}`);
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
