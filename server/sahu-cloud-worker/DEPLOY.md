# Deploying Sahu Cloud

Sahu Cloud is a Cloudflare Worker that gives the app a free cloud brain without anyone entering a key. It accepts
OpenAI-style streaming chat requests at `/v1/chat/completions` and forwards them to OpenRouter **free** models using
your OpenRouter key, which never leaves the Worker.

- **Models:** `MODEL` first. `FALLBACK_MODEL` is tried only if `MODEL` is unavailable before the first token
  (HTTP 404, 429, 503, or no connection); never mid-stream, and not for other errors. Both must end in `:free`: if either
  doesn't, every request and `/health` return 500. The model the app asks for is ignored. Nothing is passed to the
  app until the first text token: a stream that ends with no text (or reports an error first) counts as a failure,
  so it falls back, or returns 502 `{"error":"empty_reply"}` from the last model. The app then says "My cloud brain
  didn't answer, I'll use my on-device brain." and uses Gemma where it can.
- **Cooldown:** when `MODEL` returns 429 or 503, the Worker stores a "skip until" time (now +
  `MODEL_COOLDOWN_MINUTES`, default 10) in the `cooldown` Durable Object. Until then every request goes straight to
  `FALLBACK_MODEL`, saving the ~1 s failed attempt; afterwards `MODEL` is tried again. 404 doesn't start a cooldown.
- **Reasoning:** `FALLBACK_MODEL` gets `reasoning: {"enabled": false}`. Nemotron otherwise spends all 300 tokens
  thinking and sends no text (seen live on 29 Oct 2026). If you change the fallback, check it still answers.
- **Limits:** a Durable Object counts requests per device (`DEVICE_DAILY_LIMIT`, 15) and for everyone together
  (`GLOBAL_DAILY_LIMIT`, 45). Counts reset at 00:00 UTC. Over a limit, or when OpenRouter returns 429 for both models, the
  Worker returns 429 `{"error":"daily_limit"}`. The app then falls back to Gemma on phones that can run it.
- **Request caps:** body at most 32 KB, at most 40 messages, `max_tokens` capped at 300. Only `messages` and
  `max_tokens` are read from the app; `model`, `tools`, `provider`, `route` and everything else are dropped, and
  OpenRouter gets `provider.allow_fallbacks = false`.
- **Logs:** one JSON line per upstream attempt or limit hit: `device` (first 12 hex chars of SHA-256 of the install
  ID), `model`, `status`, `ms`, and on a failed upstream call `error` (OpenRouter's error text, up to 300 characters). Never
  message content.
- **Premium voice (`/v1/tts`):** optional ElevenLabs voice, off in the app by default. The app POSTs `{"text"}` (one
  reply sentence, at most 400 characters; body at most 4 KB) with the same `X-Sahu-Token` / `X-Sahu-Device` headers.
  The Worker sends it to ElevenLabs with `ELEVEN_VOICE_ID` and `ELEVEN_MODEL` (`eleven_flash_v2_5`: lowest latency, half
  the credits) and streams back raw `pcm_22050` (16-bit mono), which the app plays without decoding. Limits, in
  characters: `DEVICE_TTS_DAILY_CHARS` (1,000 per device per UTC day) and `GLOBAL_TTS_MONTHLY_CHARS` (18,000 for everyone
  per UTC calendar month, sized for the ElevenLabs free plan's 10,000 credits at half credits per character). Over either:
  429 `{"error":"tts_limit"}`. ElevenLabs errors: 502. Characters are taken when the request is accepted and given back
  if no audio comes (ElevenLabs error, no connection, or the global limit refusing after the device counter took them). Without the `ELEVENLABS_API_KEY` secret, `/v1/tts` returns 500 and the app uses its offline voice. Logs:
  `device`, `tts`, `chars` (a count), `status`, `ms`, and ElevenLabs' error text on failure. Never the text.
- **Identity:** the app sends the app token (`X-Sahu-Token`) and a random install ID (`X-Sahu-Device`, up to 64 of
  `A-Z a-z 0-9 . _ -`). Without an `APP_TOKEN` secret the Worker refuses every request. The token ships inside the
  APK, so it only keeps out casual misuse. The limits are what actually protect your key.

## 1. Deploy the Worker

You need Node 18+ and a free Cloudflare account. Run these from `server/sahu-cloud-worker/`:

```sh
npm test                                   # Worker tests, no install needed
npx wrangler@4 login
npx wrangler@4 secret put OPENROUTER_API_KEY   # from openrouter.ai/keys
npx wrangler@4 secret put APP_TOKEN            # a long random string; pipe it in so it isn't echoed
npx wrangler@4 secret put ELEVENLABS_API_KEY   # optional, for the premium voice; from elevenlabs.io (Profile > API keys)
npx wrangler@4 deploy
```

`deploy` prints the URL, for example `https://sahu-cloud.<you>.workers.dev`. Check it with:

```sh
curl https://sahu-cloud.<you>.workers.dev/health    # → ok
curl -N https://sahu-cloud.<you>.workers.dev/v1/chat/completions \
  -H "X-Sahu-Token: <APP_TOKEN>" -H "X-Sahu-Device: test-pc-1" \
  -d '{"messages":[{"role":"user","content":"Say hi"}]}'
curl https://sahu-cloud.<you>.workers.dev/v1/tts -o hi.pcm   -H "X-Sahu-Token: <APP_TOKEN>" -H "X-Sahu-Device: test-pc-1"   -d '{"text":"Hi, I am Sahu."}'                 # raw 22,050 Hz 16-bit mono PCM
```

Durable Objects use SQLite storage (`new_sqlite_classes`), so this runs on the Workers free plan.

## 2. Build the app with it

Add these lines to `local.properties` in the repo root (the file is gitignored), then rebuild:

```properties
SAHU_CLOUD_URL=https://sahu-cloud.<you>.workers.dev
APP_TOKEN=<the same APP_TOKEN>
```

The build adds `/v1` to the URL if it's missing. With `SAHU_CLOUD_URL` set, Sahu Cloud becomes the default cloud brain until the user picks another one. Phones that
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

## Rotating the app token

`npx wrangler@4 secret put APP_TOKEN` takes effect at once, and installed builds with the old token start getting 401s
(they fall back to Gemma). Ship a new build with the new `APP_TOKEN` first.
