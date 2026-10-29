import { test, beforeEach, afterEach } from 'node:test';
import assert from 'node:assert/strict';
import worker, { Limiter, parseBody, take, isFreeModel } from '../src/index.js';

const ID = 'a1b2c3d4-e5f6-4711-8899-aabbccddeeff';

/** A LIMITER namespace backed by real Limiter instances with in-memory storage. */
function fakeNamespace() {
  const objects = new Map();
  return {
    idFromName: (name) => name,
    get: (name) => {
      if (!objects.has(name)) {
        const data = new Map();
        objects.set(name, new Limiter({ storage: { get: async (k) => data.get(k), put: async (k, v) => void data.set(k, v) } }));
      }
      const obj = objects.get(name);
      return { fetch: (url, init) => obj.fetch(new Request(url, init)) };
    },
  };
}

let env;
let upstreamCalls;
let upstreamStatus; // per model
const realFetch = globalThis.fetch;

beforeEach(() => {
  env = {
    APP_KEY: 'app-secret',
    OPENROUTER_API_KEY: 'or-secret',
    MODEL: 'primary/model:free',
    FALLBACK_MODEL: 'fallback/model:free',
    PER_MINUTE: '3',
    PER_DAY: '5',
    LIMITER: fakeNamespace(),
  };
  upstreamCalls = [];
  upstreamStatus = {};
  globalThis.fetch = async (url, init) => {
    const body = JSON.parse(init.body);
    upstreamCalls.push({ url, headers: init.headers, body });
    const status = upstreamStatus[body.model] ?? 200;
    return new Response(status === 200 ? 'data: {"choices":[{"delta":{"content":"hi"}}]}\n\ndata: [DONE]\n\n' : 'err', { status });
  };
});
afterEach(() => {
  globalThis.fetch = realFetch;
});

function call(body = { model: 'whatever', max_tokens: 200, messages: [{ role: 'user', content: 'hello' }] }, headers = {}) {
  return worker.fetch(
    new Request('https://sahu.example/v1/chat/completions', {
      method: 'POST',
      headers: { 'X-Sahu-App': 'app-secret', Authorization: `Bearer ${ID}`, ...headers },
      body: typeof body === 'string' ? body : JSON.stringify(body),
    }),
    env,
  );
}

test('streams from the primary model with the server key, ignoring the client model', async () => {
  const res = await call({ model: 'openai/gpt-5', max_tokens: 5000, messages: [{ role: 'user', content: 'hello' }] });
  assert.equal(res.status, 200);
  assert.equal(res.headers.get('Content-Type'), 'text/event-stream');
  assert.match(await res.text(), /"hi"/);
  assert.equal(upstreamCalls.length, 1);
  const { headers, body } = upstreamCalls[0];
  assert.equal(headers.Authorization, 'Bearer or-secret');
  assert.equal(body.model, 'primary/model:free');
  assert.equal(body.max_tokens, 300); // clamped
  assert.equal(body.stream, true);
  assert.deepEqual(body.provider, { allow_fallbacks: false });
});

test('falls back to the second model when the primary fails', async () => {
  upstreamStatus['primary/model:free'] = 429;
  const res = await call();
  assert.equal(res.status, 200);
  assert.equal(res.headers.get('X-Sahu-Model'), 'fallback/model:free');
  assert.deepEqual(upstreamCalls.map((c) => c.body.model), ['primary/model:free', 'fallback/model:free']);
});

test('502 when both models fail', async () => {
  upstreamStatus['primary/model:free'] = 500;
  upstreamStatus['fallback/model:free'] = 503;
  assert.equal((await call()).status, 502);
});

test('refuses to run with a paid model configured', async () => {
  env.FALLBACK_MODEL = 'openai/gpt-5';
  assert.equal((await call()).status, 500);
  assert.equal(upstreamCalls.length, 0);
});

test('rejects a wrong app key or a missing install ID', async () => {
  assert.equal((await call(undefined, { 'X-Sahu-App': 'nope' })).status, 401);
  assert.equal((await call(undefined, { Authorization: 'Bearer short' })).status, 401);
  assert.equal(upstreamCalls.length, 0);
});

test('rejects bad bodies', async () => {
  assert.equal((await call('not json')).status, 400);
  assert.equal((await call({ messages: [] })).status, 400);
  assert.equal((await call({ messages: [{ role: 'tool', content: 'x' }] })).status, 400);
  assert.equal((await call({ messages: [{ role: 'user', content: 'x'.repeat(33_000) }] })).status, 413);
});

test('per-minute limit per install, other installs unaffected', async () => {
  for (let i = 0; i < 3; i++) assert.equal((await call()).status, 200);
  const limited = await call();
  assert.equal(limited.status, 429);
  assert.ok(Number(limited.headers.get('Retry-After')) > 0);
  assert.equal((await call(undefined, { Authorization: 'Bearer 00000000-0000-0000-0000-000000000000' })).status, 200);
});

test('take(): minute and day windows reset', async () => {
  const data = new Map();
  const storage = { get: async (k) => data.get(k), put: async (k, v) => void data.set(k, v) };
  const limits = { perMinute: 2, perDay: 3 };
  const t0 = Date.UTC(2026, 9, 29, 10, 0, 0);
  assert.ok((await take(storage, limits, t0)).ok);
  assert.ok((await take(storage, limits, t0 + 1000)).ok);
  assert.equal((await take(storage, limits, t0 + 2000)).retryAfter, 58); // minute full
  assert.ok((await take(storage, limits, t0 + 60_000)).ok); // next minute
  const day = await take(storage, limits, t0 + 120_000); // day full
  assert.equal(day.ok, false);
  assert.ok(day.retryAfter > 3600);
  assert.ok((await take(storage, limits, Date.UTC(2026, 9, 30, 0, 0, 1))).ok); // next UTC day
});

test('parseBody and isFreeModel', () => {
  assert.equal(parseBody('{"messages":[{"role":"user","content":"x"}]}').maxTokens, 200);
  assert.equal(parseBody('{"messages":[{"role":"user","content":5}]}'), null);
  assert.ok(isFreeModel('google/gemma-4-31b-it:free'));
  assert.ok(!isFreeModel('openrouter/auto'));
  assert.ok(!isFreeModel('bad model:free'));
});
