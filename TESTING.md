# HeySahu — team test build 0.9.0-test

Thank you for testing! This is an early build. Nothing here has been tried on real phones yet, so you are the first.
Please be honest about everything that feels slow, wrong or confusing.

## 1. Install

1. Get the file **HeySahu-0.9.0-test.apk** (about 167 MB) onto your phone (WhatsApp, Drive, USB, …).
2. Tap it. Android will say it can't install apps from this source: tap **Settings**, turn on **Allow from this source**, go back, and tap **Install**.
   (The exact words differ by phone: "Install unknown apps", "Allow from this source".)
3. If Play Protect warns you, choose **Install anyway**. This is a test build, so it isn't on the Play Store yet.
4. Open **HeySahu**. You'll see a short robot animation, then the home screen.

To update later: install the new APK over the old one. To remove: long-press the icon › Uninstall.

## 2. First run: permissions

HeySahu asks for each permission only when it first needs it, and tells you why:

| When | Permission | Why |
|---|---|---|
| First tap on the mic | **Microphone** (required) and **Notifications** | To hear you; a notification shows while it's listening |
| First "call …" or "message …" | **Contacts** | To find the person; contacts stay on the phone |
| First "Plan my day" | **Calendar** | To read today's events |

If you said "Don't allow" by mistake: Android Settings › Apps › HeySahu › Permissions.

## 3. How to use it

- **Tap the round mic** and talk. Tap it again while Sahu is talking to stop.
- **Hold the mic** to turn the wake words on or off. When on, say **"Hey Sahu"** or **"Sahana"** from anywhere.
- After Sahu answers, it listens for 5 more seconds, so you can just keep talking.
- **"Let's talk"** card: a longer conversation, until you're quiet for 8 seconds or say "bye".
- **"Plan my day"** card: today's calendar and your next alarm.
- **You** tab: everything Sahu remembers about you. **Chats** tab: past conversations.
- **Gear icon**: settings.

## 4. What works in this build

- The home screen, robot faces and animations.
- Wake words "Hey Sahu" and "Sahana", fully on the phone.
- Speech recognition (English), fully on the phone.
- Phone actions: alarms, timers, time and date, battery, flashlight, opening apps, calling or messaging a contact (Sahu
  opens the dialer or messages with everything filled in; **you** press call or send), directions, calendar events,
  Wi-Fi/Bluetooth/volume panels, "plan my day".
- Memory: "remember that …", "what do you remember about …", "forget …".
- **Chatting** needs a brain. In this build that means a **cloud brain with your OWN free OpenRouter key**:
  1. Go to openrouter.ai, sign in, open **Keys**, and create a key. You don't need to add any money.
  2. On openrouter.ai/models, pick a model marked **(free)**. Copy its ID; it ends in **`:free`**.
  3. In HeySahu: **gear › OpenRouter**. Paste the model ID and the key, then tap **Save**.
  4. In the **Brain** section, set **Default cloud brain** to **OpenRouter** and keep **Brain mode** on **Auto**.

  HeySahu only ever uses `:free` models, so it can't spend money. Only the text of what you say is sent, never your
  voice. Please don't share your key with anyone, including in test notes.

## 5. What doesn't work yet

- **The offline brain.** There's no in-app download yet. Without a cloud key, Sahu will tell you its brain isn't set up,
  but phone actions still work.
- **The natural voices** (Kokoro and Piper) aren't included, so Sahu uses your phone's built-in voice.
- No onboarding screens yet.

## 6. Test checklist (please do all 10)

Write down your answers, then send them (see section 7).

1. **Wake word "Hey Sahu":** stand about 1 metre from the phone. Say it 10 times, waiting for Sahu each time. How many of the 10 did it hear?
2. **Wake word "Sahana":** the same, 10 times from 1 m. How many did it hear?
3. **False wake-ups:** leave wake words on for 10 minutes while the TV is on or people are talking nearby. How many times did Sahu wake up by itself?
4. **Speech accuracy:** tap the mic and say: "What's the weather like in Hyderabad today", "Remind me to buy milk", "Tell me a short joke". Write down what appeared on the screen for each.
5. **Alarm:** "Set an alarm for 7 am." Is the alarm in your clock app?
6. **Flashlight:** "Turn on the flashlight", then "Turn off the flashlight."
7. **Open an app:** "Open YouTube" (or any app you have).
8. **Call confirm card:** "Call [someone in your contacts]." A card should appear. Say **"no"**: nothing should happen. Try again and say **"yes"**: the dialer should open with the number, **without calling**.
9. **Memory:** "Remember that my favourite colour is blue." Then check the **You** tab. Ask "What do you remember about my favourite colour?" Then say "Forget my favourite colour" and answer "yes". Is it gone from the You tab?
10. **Cancel and locked phone:**
    - While Sahu is talking, tap the mic. Does it stop at once?
    - Turn wake words on, lock the phone and wait **5 minutes**, then say "Hey Sahu". Did it answer while locked?

## 7. Sending your results

Please send all three of these to the team chat:

1. **The test log:** on the home screen, tap the small **"dbg"** at the top left, then **Share test log**, and send the file.
   It contains HeySahu's own technical messages only: what Sahu heard and replied as text, timings, and any errors.
   It also lists your phone model, Android version and app version. No audio, no contacts and no keys.
2. **Your phone model**, for example "Redmi Note 13, Android 14".
3. **Your notes:** the 10 checklist answers, plus anything slow, wrong or confusing. Screenshots help.
