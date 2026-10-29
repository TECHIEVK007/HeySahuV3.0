# Deploying Sahu Cloud

Sahu Cloud is a Cloudflare Worker that gives the app a free cloud brain without anyone entering a key. It accepts
OpenAI-style streaming chat requests at `/v1/chat/completions` and forwards them to OpenRouter **free** models using
your OpenRouter key, which never leaves the Worker.

- **Models:** `MODEL` first, then `FALLBACK_MODEL` if the first fails before streaming starts. Both must end in `:free`.
  If either one doesn't, the Worker refuses every request. The model the app asks for is ignored.
- **Limits:** a Durable Object counts requests per app install (`PER_MINUTE`, `PER_DAY`) and for everyone together
  (`GLOBAL_PER_MINUTE`, `GLOBAL_PER_DAY`). Days are UTC. Over a limit, the Worker returns 429, and the app falls back
  to Gemma on the phone (or says the cloud is busy on phones that can't run Gemma).
- **Request caps:** at most 40 messages and 24,000 characters per request, and `max_tokens` capped at 300.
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

With `sahu.cloud.url` set, Sahu Cloud becomes the default cloud brain until the user picks another one. Its URL,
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

## Rotating the app key

`npx wrangler@4 secret put APP_KEY` takes effect at once, and installed builds with the old key start getting 401s
(they fall back to Gemma). Ship a new build with the new `sahu.cloud.appKey` first.
