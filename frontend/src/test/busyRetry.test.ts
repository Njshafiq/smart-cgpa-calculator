import {
  busyRetryDelayMs,
  BUSY_RETRY_DELAYS_MS,
  BUSY_RETRY_MAX_DELAY_MS,
  clientIdHeaders,
  CLIENT_ID_HEADER,
  CLIENT_ID_STORAGE_KEY,
  fetchWithBusyRetry,
  fetchWithWakeAndBusyRetry,
  getClientId,
  isBusyPartialResponse,
  isBusyPartialResult,
  parseRetryAfterMs,
  ParseTimeoutError,
  serverBusyFinalMessage,
  SERVER_BUSY_MESSAGE,
  type ClientIdStorage,
} from '../config/api';

console.log('--- Running Server Busy / 429 Retry + Client Id Tests ---');

let passedTests = 0;
function assert(condition: boolean, message: string) {
  if (!condition) throw new Error(`Assertion failed: ${message}`);
  passedTests++;
}

const noSleep = async () => {};
const recordingSleep = (delays: number[]) => async (ms: number) => {
  delays.push(ms);
};
const jsonResponse = (status: number, body: unknown, headers?: Record<string, string>) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json', ...headers },
  });
const busyPartial = () =>
  jsonResponse(200, {
    subjects: [],
    timedOut: true,
    needsManualReview: true,
    extractionWarnings: ['Server is busy right now; please retry shortly.'],
  });
const okResult = () => jsonResponse(200, { subjects: [{ subjectCode: 'CS3351' }] });
const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

async function main() {
  // Busy-partial classification
  assert(SERVER_BUSY_MESSAGE === 'Server busy — retrying…', 'busy status message is exact');
  assert(BUSY_RETRY_DELAYS_MS.length === 5, 'at most 5 busy retries by default');
  assert(
    isBusyPartialResult({
      subjects: [],
      timedOut: true,
      extractionWarnings: ['Server is busy — try again'],
    }),
    'timedOut + "Server is busy" warning + no subjects is a busy partial',
  );
  assert(
    isBusyPartialResult({ timedOut: true, extractionWarnings: ['server IS busy'] }),
    'busy warning match is case-insensitive',
  );
  assert(
    !isBusyPartialResult({
      subjects: [],
      timedOut: true,
      extractionWarnings: ['Parsing timed out on the server.'],
    }),
    'plain parse-timeout partial is not a busy rejection',
  );
  assert(
    !isBusyPartialResult({
      subjects: [{ subjectCode: 'CS3351' }],
      timedOut: true,
      extractionWarnings: ['Server is busy'],
    }),
    'partial with extracted subjects is usable, not retried away',
  );
  assert(
    !isBusyPartialResult({ subjects: [], timedOut: false, extractionWarnings: ['Server is busy'] }),
    'busy warning without timedOut is not a busy partial',
  );
  assert(!isBusyPartialResult(null) && !isBusyPartialResult('busy') && !isBusyPartialResult({}),
    'non-object / empty results are not busy partials');

  // Peeking does not consume the caller's body
  {
    const res = busyPartial();
    assert(await isBusyPartialResponse(res), 'peek detects the busy partial');
    const data = await res.json();
    assert(data.timedOut === true, 'original body is still readable after peek (clone)');
    assert(!(await isBusyPartialResponse(jsonResponse(503, { timedOut: true }))),
      'non-200 is never a busy partial');
    assert(!(await isBusyPartialResponse(new Response('not json', { status: 200 }))),
      'unparseable 200 body is not a busy partial');
  }

  // Retry-After parsing and delay computation (jitter + cap)
  assert(parseRetryAfterMs('7') === 7000, 'Retry-After delta-seconds parses');
  assert(parseRetryAfterMs('0') === 0, 'Retry-After 0 parses');
  assert(parseRetryAfterMs(null) === null && parseRetryAfterMs('soon') === null,
    'missing/invalid Retry-After is null');
  {
    const now = Date.parse('Wed, 23 Dec 2026 12:00:00 GMT');
    assert(parseRetryAfterMs('Wed, 23 Dec 2026 12:00:09 GMT', now) === 9000,
      'Retry-After HTTP-date parses relative to now');
    assert(parseRetryAfterMs('Wed, 23 Dec 2026 11:59:00 GMT', now) === 0,
      'past Retry-After date clamps to 0');
  }
  assert(busyRetryDelayMs(4000, null, () => 0) === 3000, 'jitter low bound is -25% of base');
  assert(busyRetryDelayMs(4000, null, () => 1) === 5000, 'jitter high bound is +25% of base');
  assert(busyRetryDelayMs(4000, 10000, () => 0) === 10000, 'Retry-After is honoured exactly at zero jitter');
  assert(busyRetryDelayMs(4000, 10000, () => 0.5) === 10500, 'jitter is added on top of Retry-After');
  assert(busyRetryDelayMs(4000, 120000, () => 0.5) === BUSY_RETRY_MAX_DELAY_MS,
    'huge Retry-After is capped');

  // Busy partials retry until success; onRetry reports reason + delay
  {
    const responses = [busyPartial, busyPartial, okResult];
    let calls = 0;
    const retries: string[] = [];
    const res = await fetchWithBusyRetry(async () => responses[calls++](), {
      delaysMs: [1, 1, 1],
      sleep: noSleep,
      random: () => 0.5,
      onRetry: (i) => retries.push(`${i.reason}:${i.lastStatus}:${i.attempt}/${i.maxAttempts}`),
    });
    assert(res.status === 200 && calls === 3, 'busy partials retry until success');
    assert(retries.length === 2 && retries.every((r) => r.startsWith('server-busy:200:')),
      'onRetry reported each busy partial');
    const data = await res.json();
    assert(data.subjects.length === 1, 'successful body is readable by the caller');
  }

  // 429 retries, honouring Retry-After (capped) over the base delay
  {
    const responses = [
      () => jsonResponse(429, { detail: 'busy' }, { 'Retry-After': '9' }),
      () => jsonResponse(429, { detail: 'busy' }, { 'Retry-After': '600' }),
      okResult,
    ];
    let calls = 0;
    const delays: number[] = [];
    const reasons: string[] = [];
    const res = await fetchWithBusyRetry(async () => responses[calls++](), {
      delaysMs: [1, 1],
      sleep: recordingSleep(delays),
      random: () => 0,
      onRetry: (i) => reasons.push(i.reason),
    });
    assert(res.status === 200 && calls === 3, '429s retry until success');
    assert(delays[0] === 9000, 'Retry-After seconds drive the wait, not the base delay');
    assert(delays[1] === BUSY_RETRY_MAX_DELAY_MS, 'Retry-After wait is capped');
    assert(reasons.every((r) => r === 'rate-limited'), 'onRetry reported rate-limited');
  }

  // Exhausted busy retries return the final response, body still readable
  {
    let calls = 0;
    const res = await fetchWithBusyRetry(
      async () => {
        calls++;
        return busyPartial();
      },
      { sleep: noSleep, random: () => 0.5 },
    );
    assert(calls === BUSY_RETRY_DELAYS_MS.length + 1, 'default budget is 5 retries then stop');
    assert(res.status === 200 && isBusyPartialResult(await res.json()),
      'final busy partial is returned unconsumed for a clear busy error');
    assert(serverBusyFinalMessage(200).includes('Retry'), 'busy final message mentions manual Retry');
    assert(serverBusyFinalMessage(429).includes('Retry'), '429 final message mentions manual Retry');
  }
  {
    let calls = 0;
    const res = await fetchWithBusyRetry(
      async () => {
        calls++;
        return jsonResponse(429, { detail: 'busy' });
      },
      { delaysMs: [1, 1], sleep: noSleep, random: () => 0.5 },
    );
    assert(res.status === 429 && calls === 3, 'exhausted 429 retries return the final 429');
  }

  // Non-busy outcomes are never busy-retried (authenticated-upload safety:
  // 502/503/network/timeout may follow a stored upload)
  for (const status of [200, 400, 401, 500, 502, 503, 504]) {
    let calls = 0;
    const res = await fetchWithBusyRetry(
      async () => {
        calls++;
        return status === 200
          ? jsonResponse(200, { subjects: [], timedOut: true, extractionWarnings: ['Parsing timed out.'] })
          : jsonResponse(status, {});
      },
      { delaysMs: [1, 1], sleep: noSleep },
    );
    assert(res.status === status && calls === 1, `${status} is not busy-retried`);
  }
  for (const failure of [new TypeError('Failed to fetch'), new ParseTimeoutError()]) {
    let calls = 0;
    let caught: unknown;
    try {
      await fetchWithBusyRetry(
        async () => {
          calls++;
          throw failure;
        },
        { delaysMs: [1, 1], sleep: noSleep },
      );
    } catch (err) {
      caught = err;
    }
    assert(caught === failure && calls === 1, `${failure.name} is not busy-retried`);
  }

  // Guest path: wake + busy share one loop with separate budgets
  {
    const responses = [
      () => jsonResponse(503, {}),
      busyPartial,
      () => jsonResponse(429, {}, { 'Retry-After': '1' }),
      okResult,
    ];
    let calls = 0;
    let wakeRetries = 0;
    let busyRetries = 0;
    const res = await fetchWithWakeAndBusyRetry(async () => responses[calls++](), {
      wakeDelaysMs: [1, 1],
      busyDelaysMs: [1, 1],
      sleep: noSleep,
      random: () => 0,
      onWakeRetry: () => wakeRetries++,
      onBusyRetry: () => busyRetries++,
    });
    assert(res.status === 200 && calls === 4, 'wake then busy failures retry to success in one loop');
    assert(wakeRetries === 1 && busyRetries === 2, 'each failure drew on its own budget/callback');
  }
  {
    // Wake budget (1) exhausts on the second 503 even though busy budget remains.
    const responses = [() => jsonResponse(503, {}), busyPartial, () => jsonResponse(503, {})];
    let calls = 0;
    const res = await fetchWithWakeAndBusyRetry(async () => responses[calls++](), {
      wakeDelaysMs: [1],
      busyDelaysMs: [1, 1, 1],
      sleep: noSleep,
      random: () => 0.5,
    });
    assert(res.status === 503 && calls === 3, 'exhausted wake budget returns the final 503');
  }

  // X-Client-Id: generated once, persisted, stable
  {
    const store = new Map<string, string>();
    const storage: ClientIdStorage = {
      getItem: (key) => store.get(key) ?? null,
      setItem: (key, value) => void store.set(key, value),
    };
    const first = getClientId(storage);
    assert(UUID_PATTERN.test(first), 'client id is a UUID');
    assert(store.get(CLIENT_ID_STORAGE_KEY) === first, 'client id is persisted to storage');
    assert(getClientId(storage) === first, 'client id is stable across calls');
    assert(clientIdHeaders(storage)[CLIENT_ID_HEADER] === first,
      'clientIdHeaders sends the stable id as X-Client-Id');

    const existing = '123e4567-e89b-42d3-a456-426614174000';
    store.set(CLIENT_ID_STORAGE_KEY, existing);
    assert(getClientId(storage) === existing, 'previously stored client id is reused');

    store.set(CLIENT_ID_STORAGE_KEY, 'not-a-uuid');
    const replaced = getClientId(storage);
    assert(UUID_PATTERN.test(replaced) && store.get(CLIENT_ID_STORAGE_KEY) === replaced,
      'invalid stored client id is replaced with a fresh UUID');
  }
  {
    const throwingStorage: ClientIdStorage = {
      getItem: () => {
        throw new Error('blocked');
      },
      setItem: () => {
        throw new Error('blocked');
      },
    };
    const first = getClientId(throwingStorage);
    assert(UUID_PATTERN.test(first) && getClientId(throwingStorage) === first,
      'storage failure falls back to a stable in-memory client id');
    assert(UUID_PATTERN.test(getClientId(null)), 'no storage still yields a UUID client id');
  }

  console.log(`Busy retry + client id tests passed: ${passedTests}`);
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
