# Deploying Sahu Cloud

Sahu Cloud is a Cloudflare Worker that gives the app a free cloud brain without anyone entering a key. It accepts
OpenAI-style streaming chat requests at `/v1/chat/completions` and forwards them to OpenRouter **free** models using
your OpenRouter key, which never leaves the Worker.

- **Models:** `MODEL` first. `FALLBACK_MODEL` is tried only if `MODEL` is unavailable before the first token
  (HTTP 404, 503, or no connection); never mid-stream, and not for other errors. Both must end in `:free`: if either
  doesn't, every request and `/health` return 500. The model the app asks for is ignored.
- **Limits:** a Durable Object counts requests per device (`DEVICE_DAILY_LIMIT`, 15) and for everyone together
  (`GLOBAL_DAILY_LIMIT`, 45). Counts reset at 00:00 UTC. Over a limit, or when OpenRouter itself returns 429, the
  Worker returns 429 `{"error":"daily_limit"}`. The app then falls back to Gemma on phones that can run it.
- **Request caps:** body at most 32 KB, at most 40 messages, `max_tokens` capped at 300. Only `messages` and
  `max_tokens` are read from the app; `model`, `tools`, `provider`, `route` and everything else are dropped, and
  OpenRouter gets `provider.allow_fallbacks = false`.
- **Logs:** one JSON line per upstream attempt or limit hit: `device` (first 12 hex chars of SHA-256 of the install
  ID), `model`, `status`, `ms`. Never message content.
- **Identity:** the app sends a random install ID (`Authorization: Bearer …`) and the app key (`X-Sahu-App`). The
  app key ships inside the APK, so it only keeps out casual misuse. The limits are what actually protect your key.

## 1. Deploy the Worker

You need Node 18+ and a free Cloudflare account. Run these from `server/sahu-cloud-worker/`:

```sh
npm test                                   # Worker tests, no install needed
npx wrangler@4 login
npx wrangler@4 secret put OPENROUTER_API_KEY   # from openrouter.ai/keys
npx wrangler@4 secret put APP_KEY              # any long random string, e.g. `openssl rand -hex 24`
npx wrangler@4 deploy
```

`deploy` prints the URL, for example `https://sahu-cloud.<you>.workers.dev`. Check it with:

```sh
curl https://sahu-cloud.<you>.workers.dev/health    # → ok
curl -N https://sahu-cloud.<you>.workers.dev/v1/chat/completions \
  -H "X-Sahu-App: <APP_KEY>" -H "Authorization: Bearer test-install-0000001" \
  -d '{"messages":[{"role":"user","content":"Say hi"}]}'
```

Durable Objects use SQLite storage (`new_sqlite_classes`), so this runs on the Workers free plan.

## 2. Build the app with it

Add these lines to `local.properties` in the repo root (the file is gitignored), then rebuild:

```properties
sahu.cloud.url=https://sahu-cloud.<you>.workers.dev/v1
sahu.cloud.appKey=<the same APP_KEY>
```

With `sahu.cloud.url` set, Sahu Cloud becomes the default cloud brain until the user picks another one. Phones that
can run Gemma (FULL_LOCAL) still start in On device mode and use it only after the user switches to Auto or Cloud only;
HYBRID and COMMAND_ONLY phones start in Auto, so they use Sahu Cloud right away. Its URL,
model and token fields in Settings can stay blank. If a user enters their own server URL, their own token and model are
required, and the install ID and app key are never sent to that server.

Without these lines, the build behaves as before: no built-in cloud brain.

## Changing models or limits

Edit `[vars]` in `wrangler.toml` and run `npx wrangler@4 deploy` again. To see which free models exist right now:

```sh
curl -s https://openrouter.ai/api/v1/models | grep -o '"id":"[^"]*:free"'
```

Free models come and go. If both configured models disappear, every request gets a 502 and the app falls back to
the phone. `npx wrangler@4 tail` shows which model failed and its HTTP status.

With 45 requests a day in total, Sahu Cloud is sized for a small test group. Raise `GLOBAL_DAILY_LIMIT` (and keep it
within your OpenRouter free-tier allowance) before a wider rollout.

## Rotating the app key

`npx wrangler@4 secret put APP_KEY` takes effect at once, and installed builds with the old key start getting 401s
(they fall back to Gemma). Ship a new build with the new `sahu.cloud.appKey` first.
