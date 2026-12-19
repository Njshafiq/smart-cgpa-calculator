import {
  fetchWithWakeRetry,
  isServerWakeFailure,
  isWakeRetryableStatus,
  serverWakeFinalMessage,
  WAKE_RETRY_DELAYS_MS,
} from '../config/api';

console.log('--- Running Server Wake Retry Tests ---');

let passedTests = 0;
function assert(condition: boolean, message: string) {
  if (!condition) throw new Error(`Assertion failed: ${message}`);
  passedTests++;
}

const fakeResponse = (status: number) => ({ status, ok: status >= 200 && status < 300 }) as Response;
const noSleep = async (_ms: number) => {};

async function main() {
  // Status classification
  assert(isWakeRetryableStatus(503) && isWakeRetryableStatus(502) && isWakeRetryableStatus(504),
    '502/503/504 are wake-retryable');
  assert(!isWakeRetryableStatus(200) && !isWakeRetryableStatus(400) && !isWakeRetryableStatus(401)
    && !isWakeRetryableStatus(500), 'other statuses are not wake-retryable');
  assert(isServerWakeFailure(null, new TypeError('Failed to fetch')), 'network TypeError is a wake failure');
  assert(!isServerWakeFailure(null, new Error('boom')), 'generic Error is not a wake failure');
  assert(WAKE_RETRY_DELAYS_MS.reduce((a, b) => a + b, 0) >= 60000,
    'total backoff covers a free-tier wake (~60s+)');

  // Retries through 503s, then succeeds; onRetry fires per retry
  {
    const statuses = [503, 503, 200];
    let calls = 0;
    const retries: number[] = [];
    const res = await fetchWithWakeRetry(
      async () => fakeResponse(statuses[calls++]),
      { delaysMs: [1, 1, 1], sleep: noSleep, onRetry: (i) => retries.push(i.lastStatus ?? -1) },
    );
    assert(res.status === 200 && calls === 3, 'retries 503s until success');
    assert(retries.length === 2 && retries.every((s) => s === 503), 'onRetry reported each 503');
  }

  // Network errors retry, then succeed
  {
    let calls = 0;
    const res = await fetchWithWakeRetry(
      async () => {
        calls++;
        if (calls < 3) throw new TypeError('Failed to fetch');
        return fakeResponse(200);
      },
      { delaysMs: [1, 1], sleep: noSleep },
    );
    assert(res.status === 200 && calls === 3, 'retries network failures until success');
  }

  // Non-wake response returns immediately, no retry
  {
    let calls = 0;
    const res = await fetchWithWakeRetry(
      async () => { calls++; return fakeResponse(400); },
      { delaysMs: [1, 1], sleep: noSleep },
    );
    assert(res.status === 400 && calls === 1, '400 is not retried');
  }

  // Exhausted retries return the final 503 for a clear final error + manual Retry
  {
    let calls = 0;
    const res = await fetchWithWakeRetry(
      async () => { calls++; return fakeResponse(503); },
      { delaysMs: [1, 1], sleep: noSleep },
    );
    assert(res.status === 503 && calls === 3, 'gives up after delays exhausted, returns final 503');
    assert(serverWakeFinalMessage(503).includes('Retry'), 'final message mentions manual Retry');
  }

  // Exhausted network retries rethrow
  {
    let calls = 0;
    let threw = false;
    try {
      await fetchWithWakeRetry(
        async () => { calls++; throw new TypeError('Failed to fetch'); },
        { delaysMs: [1], sleep: noSleep },
      );
    } catch (e) {
      threw = e instanceof TypeError;
    }
    assert(threw && calls === 2, 'gives up after network retries exhausted, rethrows');
  }

  console.log(`Wake retry tests passed: ${passedTests}`);
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
