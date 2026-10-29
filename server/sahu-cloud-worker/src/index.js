// Sahu Cloud: an OpenAI-compatible /v1/chat/completions proxy in front of OpenRouter free models.
// The OpenRouter key stays here; the app sends only its random install ID (Bearer) and the app key (X-Sahu-App).

const OPENROUTER_URL = 'https://openrouter.ai/api/v1/chat/completions';
const MAX_BODY_CHARS = 32_000;
const MAX_MESSAGES = 40;
const MAX_CHARS = 24_000;
const MAX_TOKENS = 300;
const INSTALL_ID = /^[A-Za-z0-9-]{16,64}$/;
const ROLES = new Set(['system', 'user', 'assistant']);

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname === '/health') return new Response('ok');
    if (url.pathname !== '/v1/chat/completions') return error(404, 'Not found');
    if (request.method !== 'POST') return error(405, 'Use POST');

    if (env.APP_KEY && request.headers.get('X-Sahu-App') !== env.APP_KEY) return error(401, 'Unknown app');
    const installId = (request.headers.get('Authorization') || '').replace(/^Bearer /, '');
    if (!INSTALL_ID.test(installId)) return error(401, 'Missing install ID');

    const raw = await request.text();
    if (raw.length > MAX_BODY_CHARS) return error(413, 'Request too large');
    const body = parseBody(raw);
    if (!body) return error(400, 'Bad request');

    const models = [env.MODEL, env.FALLBACK_MODEL].filter(Boolean);
    if (!models.length || !models.every(isFreeModel)) return error(500, 'Server is misconfigured'); // never a paid model

    // Per install first, then the global daily cap that protects the shared OpenRouter key.
    for (const [name, limits] of [
      [`install:${installId}`, { perMinute: num(env.PER_MINUTE, 10), perDay: num(env.PER_DAY, 150) }],
      ['global', { perMinute: num(env.GLOBAL_PER_MINUTE, 60), perDay: num(env.GLOBAL_PER_DAY, 5000) }],
    ]) {
      const limiter = env.LIMITER.get(env.LIMITER.idFromName(name));
      const res = await (await limiter.fetch('https://limiter/take', { method: 'POST', body: JSON.stringify(limits) })).json();
      if (!res.ok) return error(429, 'Daily or per-minute limit reached', { 'Retry-After': String(res.retryAfter) });
    }

    // Primary model, then the fallback. Only a failure before streaming starts can fall back.
    for (const model of models) {
      let upstream;
      try {
        upstream = await fetch(OPENROUTER_URL, {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            Authorization: `Bearer ${env.OPENROUTER_API_KEY}`,
            'X-Title': 'HeySahu',
          },
          body: JSON.stringify({
            model,
            stream: true,
            max_tokens: body.maxTokens,
            messages: body.messages,
            provider: { allow_fallbacks: false },
          }),
        });
      } catch (e) {
        console.log(`${model}: ${e}`);
        continue;
      }
      if (upstream.ok) {
        return new Response(upstream.body, {
          headers: { 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-cache', 'X-Sahu-Model': model },
        });
      }
      console.log(`${model}: HTTP ${upstream.status}`);
    }
    return error(502, 'Cloud models are unavailable');
  },
};

/** Messages and a clamped max_tokens from the client's JSON, or null if it isn't a sane chat request. The client's model is ignored. */
export function parseBody(raw) {
  let json;
  try {
    json = JSON.parse(raw);
  } catch {
    return null;
  }
  const msgs = json?.messages;
  if (!Array.isArray(msgs) || msgs.length < 1 || msgs.length > MAX_MESSAGES) return null;
  let chars = 0;
  const messages = [];
  for (const m of msgs) {
    if (!ROLES.has(m?.role) || typeof m.content !== 'string') return null;
    chars += m.content.length;
    messages.push({ role: m.role, content: m.content });
  }
  if (chars > MAX_CHARS) return null;
  const asked = Number.isInteger(json.max_tokens) && json.max_tokens > 0 ? json.max_tokens : 200;
  return { messages, maxTokens: Math.min(asked, MAX_TOKENS) };
}

export const isFreeModel = (id) => typeof id === 'string' && id.endsWith(':free') && !/\s/.test(id);

const num = (v, d) => (Number.isFinite(Number(v)) && v !== '' && v != null ? Number(v) : d);

function error(status, message, headers = {}) {
  return Response.json({ error: { message } }, { status, headers });
}

/** One instance per install ID (and one "global"): fixed one-minute and one-day (UTC) windows. */
export class Limiter {
  constructor(state) {
    this.storage = state.storage;
  }

  async fetch(request) {
    return Response.json(await take(this.storage, await request.json(), Date.now()));
  }
}

/** Counts one request if both windows have room. A single stored record, so storage never grows. */
export async function take(storage, { perMinute, perDay }, now) {
  const m = Math.floor(now / 60_000);
  const d = Math.floor(now / 86_400_000);
  const s = (await storage.get('c')) || {};
  const mc = s.m === m ? s.mc : 0;
  const dc = s.d === d ? s.dc : 0;
  if (dc >= perDay) return { ok: false, retryAfter: Math.ceil(((d + 1) * 86_400_000 - now) / 1000) };
  if (mc >= perMinute) return { ok: false, retryAfter: Math.ceil(((m + 1) * 60_000 - now) / 1000) };
  await storage.put('c', { m, mc: mc + 1, d, dc: dc + 1 });
  return { ok: true };
}
