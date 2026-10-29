// Sahu Cloud: an OpenAI-compatible /v1/chat/completions proxy in front of OpenRouter free models, and /v1/tts in front
// of ElevenLabs (the optional premium voice). The OpenRouter and ElevenLabs keys stay here; the app sends only the app token (X-Sahu-Token) and its random install ID (X-Sahu-Device).
// Logs carry only a device hash, model, status and latency, never message content or spoken text.

const OPENROUTER_URL = 'https://openrouter.ai/api/v1/chat/completions';
const MAX_BODY_BYTES = 32 * 1024;
const MAX_MESSAGES = 40;
const MAX_TOKENS = 300;
const DEVICE_ID = /^[A-Za-z0-9._-]{1,64}$/;
const ROLES = new Set(['system', 'user', 'assistant']);
// Upstream statuses that mean "this model is unavailable or busy right now", so the fallback model is tried.
const FALLBACK_STATUSES = new Set([404, 429, 503]);
const ELEVEN_URL = 'https://api.elevenlabs.io/v1/text-to-speech';
// Raw 16-bit mono PCM: no decoder on the phone, and the app measures the mouth level straight from the samples.
export const TTS_FORMAT = 'pcm_22050';
const MAX_TTS_CHARS = 400;
const MAX_TTS_BODY_BYTES = 4 * 1024;

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const models = [env.MODEL, env.FALLBACK_MODEL];
    const configured = models.every(isFreeModel); // never a paid model
    if (url.pathname === '/health') return configured ? new Response('ok') : error(500, 'Server is misconfigured');
    const tts = url.pathname === '/v1/tts';
    if (url.pathname !== '/v1/chat/completions' && !tts) return error(404, 'Not found');
    if (request.method !== 'POST') return error(405, 'Use POST');
    if (!(tts || configured) || !env.APP_TOKEN) return error(500, 'Server is misconfigured'); // no token set: closed, not open

    if (request.headers.get('X-Sahu-Token') !== env.APP_TOKEN) return error(401, 'Unknown app');
    const installId = request.headers.get('X-Sahu-Device') || '';
    if (!DEVICE_ID.test(installId)) return error(401, 'Missing device ID');
    if (tts) return speak(request, env, installId);

    if (Number(request.headers.get('Content-Length')) > MAX_BODY_BYTES) return error(413, 'Request too large');
    const bytes = await request.arrayBuffer();
    if (bytes.byteLength > MAX_BODY_BYTES) return error(413, 'Request too large');
    const body = parseBody(new TextDecoder().decode(bytes));
    if (!body) return error(400, 'Bad request');

    const start = Date.now();
    const device = await deviceHash(installId);
    // `error` is OpenRouter's own error text (never the user's messages), only on failed upstream calls.
    const log = (model, status, error) => console.log(JSON.stringify({ device, model, status, ms: Date.now() - start, error }));

    // Per device first, so a device over its limit doesn't use up the global allowance.
    for (const [name, perDay] of [
      [`device:${installId}`, num(env.DEVICE_DAILY_LIMIT, 15)],
      ['global', num(env.GLOBAL_DAILY_LIMIT, 45)],
    ]) {
      const limiter = env.LIMITER.get(env.LIMITER.idFromName(name));
      const res = await (await limiter.fetch('https://limiter/take', { method: 'POST', body: JSON.stringify({ perDay }) })).json();
      if (!res.ok) {
        log(null, 429);
        return dailyLimit(res.retryAfter);
      }
    }

    // After MODEL returned 429/503, skip it for MODEL_COOLDOWN_MINUTES and go straight to FALLBACK_MODEL.
    const cooldown = env.LIMITER.get(env.LIMITER.idFromName('cooldown'));
    const { until } = await (await cooldown.fetch('https://limiter/cooldown')).json();
    const tried = Date.now() < until ? [env.FALLBACK_MODEL] : models;

    // MODEL first; FALLBACK_MODEL only if MODEL is unavailable before any token was sent. Never mid-stream.
    for (const [i, model] of tried.entries()) {
      const last = i === tried.length - 1;
      let upstream;
      try {
        upstream = await fetch(OPENROUTER_URL, {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            Authorization: `Bearer ${env.OPENROUTER_API_KEY}`,
            'X-Title': 'HeySahu',
          },
          // Built from scratch: the client's model, tools, provider and route never reach OpenRouter.
          body: JSON.stringify({
            model,
            stream: true,
            max_tokens: body.maxTokens,
            messages: body.messages,
            provider: { allow_fallbacks: false },
            // The fallback is a reasoning model: thinking would use up max_tokens before any spoken text.
            ...(model === env.FALLBACK_MODEL ? { reasoning: { enabled: false } } : {}),
          }),
        });
      } catch {
        log(model, 'unavailable');
        if (last) break;
        continue;
      }
      if (upstream.ok) {
        // Nothing reaches the app until the first text token, so an empty or failed stream can still fall back.
        const first = await firstContent(upstream.body);
        log(model, upstream.status, first.error);
        if (first.stream) {
          return new Response(first.stream, {
            headers: { 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-cache', 'X-Sahu-Model': model },
          });
        }
        if (!last) continue;
        if (first.error === EMPTY_REPLY) return Response.json({ error: EMPTY_REPLY }, { status: 502 });
        break;
      }
      log(model, upstream.status, await upstreamError(upstream));
      if (model === env.MODEL && (upstream.status === 429 || upstream.status === 503)) {
        const until = Date.now() + num(env.MODEL_COOLDOWN_MINUTES, 10) * 60_000;
        await cooldown.fetch('https://limiter/cooldown', { method: 'POST', body: JSON.stringify({ until }) });
      }
      if (!last && FALLBACK_STATUSES.has(upstream.status)) continue;
      if (upstream.status === 429) return dailyLimit(upstream.headers.get('Retry-After'));
      break;
    }
    return error(502, 'Cloud models are unavailable');
  },
};

/** POST /v1/tts {"text"}: one sentence (at most 400 chars) as streamed PCM from ElevenLabs, within the character limits. */
async function speak(request, env, installId) {
  if (!env.ELEVENLABS_API_KEY || !env.ELEVEN_VOICE_ID || !env.ELEVEN_MODEL) return error(500, 'Server is misconfigured');
  if (Number(request.headers.get('Content-Length')) > MAX_TTS_BODY_BYTES) return error(413, 'Request too large');
  const bytes = await request.arrayBuffer();
  if (bytes.byteLength > MAX_TTS_BODY_BYTES) return error(413, 'Request too large');
  let text;
  try {
    text = JSON.parse(new TextDecoder().decode(bytes)).text;
  } catch {
    return error(400, 'Bad request');
  }
  if (typeof text !== 'string' || !text.trim()) return error(400, 'Bad request');
  if (text.length > MAX_TTS_CHARS) return error(413, 'Text too long');

  const start = Date.now();
  const device = await deviceHash(installId);
  const log = (status, error) => console.log(JSON.stringify({ device, tts: true, chars: text.length, status, ms: Date.now() - start, error }));

  // Per device first, so a device over its limit doesn't use up the global allowance.
  // Characters are taken up front and given back if no audio comes (global limit hit, or ElevenLabs fails).
  const charged = [];
  const chars = (limiter, n, limit, period) =>
    limiter.fetch('https://limiter/chars', { method: 'POST', body: JSON.stringify({ n, limit, period }) }).then((r) => r.json());
  const refund = () => Promise.all(charged.map(([limiter, limit, period]) => chars(limiter, -text.length, limit, period)));
  for (const [name, limit, period] of [
    [`tts:${installId}`, num(env.DEVICE_TTS_DAILY_CHARS, 1000), 'day'],
    ['tts-global', num(env.GLOBAL_TTS_MONTHLY_CHARS, 18000), 'month'],
  ]) {
    const limiter = env.LIMITER.get(env.LIMITER.idFromName(name));
    const res = await chars(limiter, text.length, limit, period);
    if (!res.ok) {
      await refund();
      log(429);
      return Response.json({ error: 'tts_limit' }, { status: 429, headers: { 'Retry-After': String(res.retryAfter) } });
    }
    charged.push([limiter, limit, period]);
  }

  let upstream;
  try {
    upstream = await fetch(`${ELEVEN_URL}/${encodeURIComponent(env.ELEVEN_VOICE_ID)}/stream?output_format=${TTS_FORMAT}`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'xi-api-key': env.ELEVENLABS_API_KEY },
      body: JSON.stringify({ text, model_id: env.ELEVEN_MODEL }),
    });
  } catch {
    await refund();
    log('unavailable');
    return error(502, 'Cloud voice is unavailable');
  }
  if (!upstream.ok) {
    await refund();
    log(upstream.status, await upstreamError(upstream));
    return error(502, 'Cloud voice is unavailable');
  }
  log(upstream.status);
  return new Response(upstream.body, { headers: { 'Content-Type': 'audio/pcm', 'Cache-Control': 'no-store', 'X-Sahu-Format': TTS_FORMAT } });
}

/** Messages and a clamped max_tokens from the client's JSON, or null if it isn't a sane chat request. Everything else is dropped. */
export function parseBody(raw) {
  let json;
  try {
    json = JSON.parse(raw);
  } catch {
    return null;
  }
  const msgs = json?.messages;
  if (!Array.isArray(msgs) || msgs.length < 1 || msgs.length > MAX_MESSAGES) return null;
  const messages = [];
  for (const m of msgs) {
    if (!ROLES.has(m?.role) || typeof m.content !== 'string') return null;
    messages.push({ role: m.role, content: m.content });
  }
  const asked = Number.isInteger(json.max_tokens) && json.max_tokens > 0 ? json.max_tokens : 200;
  return { messages, maxTokens: Math.min(asked, MAX_TOKENS) };
}

export const isFreeModel = (id) => typeof id === 'string' && id.endsWith(':free') && !/\s/.test(id);

/** First 12 hex chars of SHA-256(install ID): enough to follow one device in logs without the ID itself. */
export async function deviceHash(installId) {
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(installId));
  return [...new Uint8Array(digest).slice(0, 6)].map((b) => b.toString(16).padStart(2, '0')).join('');
}

const EMPTY_REPLY = 'empty_reply';

/**
 * Reads the SSE stream until the first text delta. Returns { stream } that replays everything read so far and then
 * the rest, or { error } if the stream ended or reported an error first (EMPTY_REPLY when it simply had no text).
 */
export async function firstContent(body) {
  const reader = body.getReader();
  const decoder = new TextDecoder();
  const seen = [];
  let buf = '';
  for (;;) {
    const { done, value } = await reader.read();
    if (done) return { error: EMPTY_REPLY };
    seen.push(value);
    buf += decoder.decode(value, { stream: true });
    let nl;
    while ((nl = buf.indexOf('\n')) >= 0) {
      const line = buf.slice(0, nl).trim();
      buf = buf.slice(nl + 1);
      if (!line.startsWith('data:')) continue; // comments / keep-alives
      const data = line.slice(5).trim();
      if (data === '[DONE]') {
        reader.cancel().catch(() => {});
        return { error: EMPTY_REPLY };
      }
      let json;
      try {
        json = JSON.parse(data);
      } catch {
        continue;
      }
      if (json.error) {
        reader.cancel().catch(() => {});
        return { error: String(json.error.message || 'stream error').slice(0, 300) };
      }
      if (json.choices?.[0]?.delta?.content) {
        return {
          stream: new ReadableStream({
            start(controller) {
              for (const chunk of seen) controller.enqueue(chunk);
            },
            async pull(controller) {
              const next = await reader.read();
              if (next.done) controller.close();
              else controller.enqueue(next.value);
            },
            cancel(reason) {
              return reader.cancel(reason);
            },
          }),
        };
      }
    }
  }
}

/** The upstream's error message (OpenRouter: plus the provider's raw note; ElevenLabs: its detail), capped at 300 chars. */
export async function upstreamError(res) {
  const text = await res.text().catch(() => '');
  try {
    const json = JSON.parse(text);
    const e = json.error || {};
    const detail = json.detail && (json.detail.message || json.detail.status || JSON.stringify(json.detail));
    return [e.message, e.metadata?.raw, detail].filter(Boolean).join(' | ').slice(0, 300);
  } catch {
    return text.slice(0, 300);
  }
}

const num = (v, d) => (v == null || v === '' || isNaN(v) ? d : Number(v));

function error(status, message) {
  return Response.json({ error: { message } }, { status });
}

function dailyLimit(retryAfter) {
  return Response.json({ error: 'daily_limit' }, { status: 429, headers: retryAfter ? { 'Retry-After': String(retryAfter) } : {} });
}

/**
 * One instance per device (and one "global"): a daily count that resets at 00:00 UTC.
 * The "cooldown" instance instead keeps when MODEL may be tried again (/cooldown: GET reads, POST sets).
 * "tts:<device>" and "tts-global" count spoken characters instead (/chars).
 */
export class Limiter {
  constructor(state) {
    this.storage = state.storage;
  }

  async fetch(request) {
    if (new URL(request.url).pathname === '/cooldown') {
      if (request.method === 'POST') {
        await this.storage.put('until', (await request.json()).until);
        return Response.json({ ok: true });
      }
      return Response.json({ until: (await this.storage.get('until')) || 0 });
    }
    if (new URL(request.url).pathname === '/chars') return Response.json(await takeChars(this.storage, await request.json(), Date.now()));
    return Response.json(await take(this.storage, await request.json(), Date.now()));
  }
}

/** Counts one request if today (UTC) still has room. A single stored record, so storage never grows. */
export async function take(storage, { perDay }, now) {
  const d = Math.floor(now / 86_400_000);
  const s = (await storage.get('c')) || {};
  const dc = s.d === d ? s.dc : 0;
  if (dc >= perDay) return { ok: false, retryAfter: Math.ceil(((d + 1) * 86_400_000 - now) / 1000) };
  await storage.put('c', { d, dc: dc + 1 });
  return { ok: true };
}

/**
 * Counts n characters if the period still has room for them (a negative n gives them back): 'day' resets at 00:00 UTC, 'month' on the 1st (UTC).
 * A single stored record per instance, so storage never grows.
 */
export async function takeChars(storage, { n, limit, period }, now) {
  const t = new Date(now);
  const p = period === 'month' ? t.getUTCFullYear() * 12 + t.getUTCMonth() : Math.floor(now / 86_400_000);
  const next = period === 'month' ? Date.UTC(t.getUTCFullYear(), t.getUTCMonth() + 1, 1) : (p + 1) * 86_400_000;
  const s = (await storage.get('t')) || {};
  const used = s.p === p ? s.used : 0;
  if (n < 0) {
    if (s.p === p) await storage.put('t', { p, used: Math.max(0, used + n) }); // a refund; never below zero or into a new period
    return { ok: true };
  }
  if (used + n > limit) return { ok: false, retryAfter: Math.ceil((next - now) / 1000) };
  await storage.put('t', { p, used: used + n });
  return { ok: true };
}
