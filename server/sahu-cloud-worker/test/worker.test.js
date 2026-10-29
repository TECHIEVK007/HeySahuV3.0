import { test, beforeEach, afterEach } from 'node:test';
import assert from 'node:assert/strict';
import worker, { Limiter, parseBody, take, takeChars, isFreeModel, deviceHash } from '../src/index.js';

const ID = 'a1b2c3d4-e5f6-4711-8899-aabbccddeeff';
const SECRET_TEXT = 'my secret diary entry';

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
let upstreamStatus; // per model: a status, or 'throw' for a network failure
let upstreamBody; // per model: the SSE body of a 200
let ttsStatus; // ElevenLabs: a status, or 'throw'
let logs;
const realFetch = globalThis.fetch;
const realLog = console.log;

beforeEach(() => {
  env = {
    APP_TOKEN: 'app-secret',
    OPENROUTER_API_KEY: 'or-secret',
    MODEL: 'primary/model:free',
    FALLBACK_MODEL: 'fallback/model:free',
    DEVICE_DAILY_LIMIT: '3',
    GLOBAL_DAILY_LIMIT: '5',
    LIMITER: fakeNamespace(),
    ELEVENLABS_API_KEY: 'xi-secret',
    ELEVEN_VOICE_ID: 'voice1',
    ELEVEN_MODEL: 'eleven_flash_v2_5',
    DEVICE_TTS_DAILY_CHARS: '1000',
    GLOBAL_TTS_MONTHLY_CHARS: '1500',
  };
  ttsStatus = 200;
  upstreamCalls = [];
  upstreamStatus = {};
  upstreamBody = {};
  logs = [];
  console.log = (...args) => logs.push(args.join(' '));
  globalThis.fetch = async (url, init) => {
    const body = JSON.parse(init.body);
    if (url.includes('elevenlabs')) {
      upstreamCalls.push({ url, headers: init.headers, body });
      if (ttsStatus === 'throw') throw new TypeError('network down');
      return new Response(ttsStatus === 200 ? new Uint8Array([1, 0, 2, 0]) : '{"detail":{"status":"quota_exceeded"}}', { status: ttsStatus });
    }
    upstreamCalls.push({ url, headers: init.headers, body });
    const status = upstreamStatus[body.model] ?? 200;
    if (status === 'throw') throw new TypeError('network down');
    return new Response(status === 200 ? (upstreamBody[body.model] ?? 'data: {"choices":[{"delta":{"content":"hi"}}]}\n\ndata: [DONE]\n\n') : 'err', { status });
  };
});
afterEach(() => {
  globalThis.fetch = realFetch;
  console.log = realLog;
});

const chat = { messages: [{ role: 'user', content: SECRET_TEXT }] };

function call(body = chat, headers = {}, id = ID) {
  return worker.fetch(
    new Request('https://sahu.example/v1/chat/completions', {
      method: 'POST',
      headers: { 'X-Sahu-Token': 'app-secret', 'X-Sahu-Device': id, ...headers },
      body: typeof body === 'string' ? body : JSON.stringify(body),
    }),
    env,
  );
}

test('streams from MODEL with the server key; client model, tools, provider and route are dropped', async () => {
  const res = await call({
    model: 'openai/gpt-5',
    max_tokens: 5000,
    tools: [{ type: 'function' }],
    provider: { allow_fallbacks: true },
    route: 'fallback',
    messages: [{ role: 'user', content: 'hello' }],
  });
  assert.equal(res.status, 200);
  assert.equal(res.headers.get('Content-Type'), 'text/event-stream');
  assert.match(await res.text(), /"hi"/);
  assert.equal(upstreamCalls.length, 1);
  const { headers, body } = upstreamCalls[0];
  assert.equal(headers.Authorization, 'Bearer or-secret');
  assert.deepEqual(Object.keys(body).sort(), ['max_tokens', 'messages', 'model', 'provider', 'stream']);
  assert.equal(body.model, 'primary/model:free');
  assert.equal(body.max_tokens, 300);
  assert.deepEqual(body.provider, { allow_fallbacks: false });
});

for (const failure of [404, 429, 503, 'throw']) {
  test(`falls back to FALLBACK_MODEL when MODEL is unavailable (${failure})`, async () => {
    upstreamStatus['primary/model:free'] = failure;
    const res = await call();
    assert.equal(res.status, 200);
    assert.equal(res.headers.get('X-Sahu-Model'), 'fallback/model:free');
    assert.deepEqual(upstreamCalls.map((c) => c.body.model), ['primary/model:free', 'fallback/model:free']);
  });
}

// What a reasoning model sends when max_tokens runs out while it is still thinking.
const REASONING_ONLY =
  ': OPENROUTER PROCESSING\n\n' +
  'data: {"choices":[{"delta":{"role":"assistant","content":"","reasoning":"The user wants"}}]}\n\n' +
  'data: {"choices":[{"delta":{"content":"","reasoning":" a greeting"},"finish_reason":"length"}]}\n\n' +
  'data: [DONE]\n\n';

test('an empty reply from MODEL falls back; the fallback text is streamed intact', async () => {
  upstreamBody['primary/model:free'] = REASONING_ONLY;
  upstreamBody['fallback/model:free'] = ': keep-alive\n\ndata: {"choices":[{"delta":{"content":"Hi "}}]}\n\ndata: {"choices":[{"delta":{"content":"Vamsi!"}}]}\n\ndata: [DONE]\n\n';
  const res = await call();
  assert.equal(res.status, 200);
  assert.equal(res.headers.get('X-Sahu-Model'), 'fallback/model:free');
  assert.equal(await res.text(), upstreamBody['fallback/model:free']);
  assert.equal(JSON.parse(logs[0]).error, 'empty_reply');
});

test('empty replies from both models → 502 empty_reply', async () => {
  upstreamBody['primary/model:free'] = REASONING_ONLY;
  upstreamBody['fallback/model:free'] = ''; // stream closed without anything
  const res = await call();
  assert.equal(res.status, 502);
  assert.deepEqual(await res.json(), { error: 'empty_reply' });
  assert.equal(upstreamCalls.length, 2);
});

test('an error event in the stream before any text falls back', async () => {
  upstreamBody['primary/model:free'] = 'data: {"error":{"message":"Provider returned error","code":429}}\n\n';
  const res = await call();
  assert.equal(res.headers.get('X-Sahu-Model'), 'fallback/model:free');
  assert.equal(JSON.parse(logs[0]).error, 'Provider returned error');
});

for (const status of [429, 503]) {
  test(`MODEL ${status} → cooldown: FALLBACK_MODEL only until it expires, then MODEL again`, async () => {
    const realNow = Date.now;
    let now = Date.UTC(2026, 9, 29, 12, 0, 0);
    Date.now = () => now;
    try {
      env.MODEL_COOLDOWN_MINUTES = '10';
      env.DEVICE_DAILY_LIMIT = env.GLOBAL_DAILY_LIMIT = '100';
      const models = () => upstreamCalls.splice(0).map((c) => c.body.model);
      upstreamStatus['primary/model:free'] = status;
      await call();
      assert.deepEqual(models(), ['primary/model:free', 'fallback/model:free']);
      delete upstreamStatus['primary/model:free']; // recovered, but still cooling down
      now += 9 * 60_000;
      const res = await call();
      assert.equal(res.headers.get('X-Sahu-Model'), 'fallback/model:free');
      assert.deepEqual(models(), ['fallback/model:free']);
      now += 60_000; // 10 minutes after the failure
      assert.equal((await call()).headers.get('X-Sahu-Model'), 'primary/model:free');
      assert.deepEqual(models(), ['primary/model:free']);
    } finally {
      Date.now = realNow;
    }
  });
}

test('MODEL 404 falls back without a cooldown', async () => {
  upstreamStatus['primary/model:free'] = 404;
  await call();
  delete upstreamStatus['primary/model:free'];
  upstreamCalls.length = 0;
  await call();
  assert.deepEqual(upstreamCalls.map((c) => c.body.model), ['primary/model:free']);
});

test('no fallback for other upstream errors', async () => {
  upstreamStatus['primary/model:free'] = 500;
  assert.equal((await call()).status, 502);
  assert.equal(upstreamCalls.length, 1);
});

test('upstream 429 on both models → 429 daily_limit, each model tried once', async () => {
  upstreamStatus['primary/model:free'] = 429;
  upstreamStatus['fallback/model:free'] = 429;
  const res = await call();
  assert.equal(res.status, 429);
  assert.deepEqual(await res.json(), { error: 'daily_limit' });
  assert.deepEqual(upstreamCalls.map((c) => c.body.model), ['primary/model:free', 'fallback/model:free']);
});

test('502 when both models are unavailable', async () => {
  upstreamStatus['primary/model:free'] = 503;
  upstreamStatus['fallback/model:free'] = 404;
  assert.equal((await call()).status, 502);
});

test('refuses to run unless both models are :free', async () => {
  env.FALLBACK_MODEL = 'openai/gpt-5';
  assert.equal((await call()).status, 500);
  delete env.FALLBACK_MODEL;
  assert.equal((await call()).status, 500);
  const health = await worker.fetch(new Request('https://sahu.example/health'), env);
  assert.equal(health.status, 500);
  assert.equal(upstreamCalls.length, 0);
});

test('rejects a wrong token or a bad device ID; closed when no token is configured', async () => {
  assert.equal((await call(undefined, { 'X-Sahu-Token': 'nope' })).status, 401);
  assert.equal((await call(undefined, {}, '')).status, 401);
  assert.equal((await call(undefined, {}, 'has space')).status, 401);
  assert.equal((await call(undefined, {}, 'test-pc-1')).status, 200);
  delete env.APP_TOKEN;
  assert.equal((await call(undefined, { 'X-Sahu-Token': '' })).status, 500);
  assert.equal(upstreamCalls.length, 1);
});

test('rejects bad bodies; 32 KB cap in bytes', async () => {
  assert.equal((await call('not json')).status, 400);
  assert.equal((await call({ messages: [] })).status, 400);
  assert.equal((await call({ messages: [{ role: 'tool', content: 'x' }] })).status, 400);
  // 11,000 three-byte characters: under 32 K characters but over 32 KB.
  assert.equal((await call({ messages: [{ role: 'user', content: 'अ'.repeat(11_000) }] })).status, 413);
  assert.equal((await call({ messages: [{ role: 'user', content: 'x'.repeat(30_000) }] })).status, 200);
});

test('device daily limit → 429 daily_limit; other devices unaffected until the global limit', async () => {
  for (let i = 0; i < 3; i++) assert.equal((await call()).status, 200);
  const limited = await call();
  assert.equal(limited.status, 429);
  assert.deepEqual(await limited.json(), { error: 'daily_limit' });
  assert.ok(Number(limited.headers.get('Retry-After')) > 0);
  const other = '00000000-0000-0000-0000-000000000000';
  assert.equal((await call(undefined, {}, other)).status, 200);
  assert.equal((await call(undefined, {}, other)).status, 200); // global: 5 used
  assert.equal((await call(undefined, {}, other)).status, 429); // global limit
});

test('logs only device hash, model, status and latency', async () => {
  upstreamStatus['primary/model:free'] = 503;
  await call();
  assert.equal(logs.length, 2);
  for (const line of logs) {
    const entry = JSON.parse(line);
    assert.deepEqual(Object.keys(entry), ['device', 'model', 'status', 'ms', ...('error' in entry ? ['error'] : [])]);
    assert.equal(entry.device, await deviceHash(ID));
    assert.ok(!line.includes(SECRET_TEXT) && !line.includes(ID));
  }
  assert.deepEqual(logs.map((l) => JSON.parse(l).status), [503, 200]);
  assert.equal(JSON.parse(logs[0]).error, 'err'); // upstream's text, not the user's
});

test('take(): daily window resets at 00:00 UTC', async () => {
  const data = new Map();
  const storage = { get: async (k) => data.get(k), put: async (k, v) => void data.set(k, v) };
  const limits = { perDay: 2 };
  const t0 = Date.UTC(2026, 9, 29, 23, 0, 0);
  assert.ok((await take(storage, limits, t0)).ok);
  assert.ok((await take(storage, limits, t0 + 1000)).ok);
  const full = await take(storage, limits, t0 + 2000);
  assert.equal(full.ok, false);
  assert.equal(full.retryAfter, 3598); // until midnight UTC
  assert.ok((await take(storage, limits, Date.UTC(2026, 9, 30, 0, 0, 0))).ok);
});

test('parseBody and isFreeModel', () => {
  assert.equal(parseBody('{"messages":[{"role":"user","content":"x"}]}').maxTokens, 200);
  assert.equal(parseBody('{"messages":[{"role":"user","content":5}]}'), null);
  assert.ok(isFreeModel('google/gemma-4-31b-it:free'));
  assert.ok(!isFreeModel('openrouter/auto'));
  assert.ok(!isFreeModel('bad model:free'));
});

function say(text, headers = {}, id = ID) {
  return worker.fetch(
    new Request('https://sahu.example/v1/tts', {
      method: 'POST',
      headers: { 'X-Sahu-Token': 'app-secret', 'X-Sahu-Device': id, ...headers },
      body: typeof text === 'string' ? JSON.stringify({ text }) : text.raw,
    }),
    env,
  );
}

test('tts: streams PCM from ElevenLabs with the server key, voice and model; works without chat models', async () => {
  delete env.MODEL;
  const res = await say(SECRET_TEXT);
  assert.equal(res.status, 200);
  assert.equal(res.headers.get('Content-Type'), 'audio/pcm');
  assert.deepEqual([...new Uint8Array(await res.arrayBuffer())], [1, 0, 2, 0]);
  const [up] = upstreamCalls;
  assert.equal(up.url, 'https://api.elevenlabs.io/v1/text-to-speech/voice1/stream?output_format=pcm_22050');
  assert.equal(up.headers['xi-api-key'], 'xi-secret');
  assert.deepEqual(up.body, { text: SECRET_TEXT, model_id: 'eleven_flash_v2_5' });
});

test('tts: same auth as chat; closed without a key', async () => {
  assert.equal((await say('hi', { 'X-Sahu-Token': 'nope' })).status, 401);
  assert.equal((await say('hi', {}, 'has space')).status, 401);
  delete env.ELEVENLABS_API_KEY;
  assert.equal((await say('hi')).status, 500);
  assert.equal(upstreamCalls.length, 0);
});

test('tts: text at most 400 chars, body at most 4 KB, must be a non-empty string', async () => {
  assert.equal((await say('x'.repeat(401))).status, 413);
  assert.equal((await say({ raw: JSON.stringify({ text: 'x', pad: 'y'.repeat(5000) }) })).status, 413);
  assert.equal((await say({ raw: 'not json' })).status, 400);
  assert.equal((await say({ raw: '{"text":5}' })).status, 400);
  assert.equal((await say('  ')).status, 400);
  assert.equal(upstreamCalls.length, 0);
  assert.equal((await say('x'.repeat(400))).status, 200);
});

test('tts: 1,000 chars per device per day, then the global monthly budget → 429 tts_limit', async () => {
  assert.equal((await say('x'.repeat(400))).status, 200);
  assert.equal((await say('x'.repeat(400))).status, 200);
  const limited = await say('x'.repeat(201)); // 1,001 > 1,000
  assert.equal(limited.status, 429);
  assert.deepEqual(await limited.json(), { error: 'tts_limit' });
  assert.ok(Number(limited.headers.get('Retry-After')) > 0);
  assert.equal((await say('x'.repeat(200))).status, 200); // exactly 1,000
  const other = '00000000-0000-0000-0000-000000000000';
  assert.equal((await say('x'.repeat(400), {}, other)).status, 200); // global: 1,400 of 1,500
  assert.equal((await say('x'.repeat(101), {}, other)).status, 429);
  assert.equal(upstreamCalls.length, 4);
});

test('tts: ElevenLabs failure → 502; logs never contain the text', async () => {
  ttsStatus = 401;
  assert.equal((await say(SECRET_TEXT)).status, 502);
  ttsStatus = 'throw';
  assert.equal((await say(SECRET_TEXT)).status, 502);
  ttsStatus = 200;
  await say(SECRET_TEXT);
  assert.equal(logs.length, 3);
  for (const line of logs) assert.ok(!line.includes(SECRET_TEXT) && !line.includes(ID));
  assert.deepEqual(logs.map((l) => JSON.parse(l).status), [401, 'unavailable', 200]);
  assert.equal(JSON.parse(logs[0]).error, 'quota_exceeded');
});

test('takeChars(): day resets at 00:00 UTC, month on the 1st (UTC)', async () => {
  const data = new Map();
  const storage = { get: async (k) => data.get(k), put: async (k, v) => void data.set(k, v) };
  const t0 = Date.UTC(2026, 9, 31, 23, 0, 0);
  assert.ok((await takeChars(storage, { n: 10, limit: 15, period: 'month' }, t0)).ok);
  const full = await takeChars(storage, { n: 6, limit: 15, period: 'month' }, t0);
  assert.equal(full.ok, false);
  assert.equal(full.retryAfter, 3600); // until 1 Nov 00:00 UTC
  assert.ok((await takeChars(storage, { n: 15, limit: 15, period: 'month' }, Date.UTC(2026, 10, 1))).ok);
  data.clear();
  assert.ok((await takeChars(storage, { n: 15, limit: 15, period: 'day' }, t0)).ok);
  assert.equal((await takeChars(storage, { n: 1, limit: 15, period: 'day' }, t0 + 1000)).retryAfter, 3599);
  assert.ok((await takeChars(storage, { n: 1, limit: 15, period: 'day' }, Date.UTC(2026, 10, 1))).ok);
});

test('tts: characters come back when ElevenLabs fails before any audio, or the global limit refuses', async () => {
  ttsStatus = 401;
  for (let i = 0; i < 5; i++) assert.equal((await say('x'.repeat(400))).status, 502); // 2,000 chars, none kept
  ttsStatus = 'throw';
  assert.equal((await say('x'.repeat(400))).status, 502);
  ttsStatus = 200;
  assert.equal((await say('x'.repeat(400))).status, 200);
  assert.equal((await say('x'.repeat(400))).status, 200);
  assert.equal((await say('x'.repeat(200))).status, 200); // device: exactly 1,000 used
  assert.equal((await say('x')).status, 429);
  // Global (1,500): 1,000 used. A second device is refused globally and keeps its own daily allowance.
  const other = '00000000-0000-0000-0000-000000000000';
  assert.equal((await say('x'.repeat(400), {}, other)).status, 200); // global 1,400
  assert.equal((await say('x'.repeat(400), {}, other)).status, 429); // global refuses; device refunded
  assert.equal((await say('x'.repeat(100), {}, other)).status, 200); // global exactly 1,500
});

test('takeChars(): a refund never goes below zero or into the next period', async () => {
  const data = new Map();
  const storage = { get: async (k) => data.get(k), put: async (k, v) => void data.set(k, v) };
  const t0 = Date.UTC(2026, 9, 30, 12);
  await takeChars(storage, { n: 10, limit: 15, period: 'day' }, t0);
  await takeChars(storage, { n: -50, limit: 15, period: 'day' }, t0);
  assert.equal(data.get('t').used, 0);
  await takeChars(storage, { n: 10, limit: 15, period: 'day' }, t0);
  await takeChars(storage, { n: -10, limit: 15, period: 'day' }, Date.UTC(2026, 9, 31, 1)); // after midnight
  assert.equal(data.get('t').used, 10);
});
