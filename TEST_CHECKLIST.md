# VoicePilot Local — Test Checklist

Use voice Push-to-Talk, wake-phrase background listening (`hey pilot <command>`), or the Text Command Fallback bar in the Pilot Console.

## 1. Core Parser, Fuzzy Matching & Chaining
- [ ] `open Spotify` → Launches Spotify, speaks `"Opening Spotify."`
- [ ] `please hey can you open Spotify` → Filler words stripped, launches Spotify.
- [ ] `open Spotfy` → Levenshtein fuzzy match triggers `"Did you mean Spotify?"`; `yes` launches, `no` cancels.
- [ ] `open Instagram then search john` → Executes 2-step chain.
- [ ] `open Spotify then play then volume up` → Executes 3-step chain.
- [ ] `open Spotify then play then next then pause` → Rejects >3 steps with clear error.
- [ ] `stop` / `cancel` / `never mind` → Immediately halts active listening, TTS, or pending confirmation.

## 2. Media, System & Timers
- [ ] `play` → Dispatches media play.
- [ ] `next` → Skips to next track.
- [ ] `scroll down twice` → Scrolls active screen down 2 times (requires Accessibility).
- [ ] `type this in Notes` → Opens Notes and inserts `"this"` into non-password field.
- [ ] `set a timer for 10 minutes` → Starts 10-minute timer via Clock intent.
- [ ] `read notifications` → Summarizes notifications and redacts OTP codes / card numbers / banking alerts.

## 3. Calls, SMS & Messaging Confirmation Gates
- [ ] `text John I'm late` → Reads back `"Message ready for John: \"I'm late\". Say send or cancel."` Does NOT send yet.
- [ ] `confirm` / `send` → Sends SMS via `SmsManager`.
- [ ] `text John I'm late` followed by `cancel` → Speaks `"Action cancelled."` and clears pending action.
- [ ] `call Mom` → Asks confirmation before placing call.
- [ ] `call now Mom` → Places call immediately without confirmation prompt.

## 4. Instagram & TikTok Flows (No Bulk/Spam)
- [ ] `open Instagram` → Switches context to Instagram.
- [ ] `search john` → Searches `john` inside Instagram.
- [ ] `open latest post` → Opens top post on profile.
- [ ] `comment nice setup` → Drafts comment into input WITHOUT pressing Post; reads back exact text and waits.
- [ ] `confirm` / `post` → Presses Post only after explicit confirmation.
- [ ] `open TikTok` → Opens TikTok.
- [ ] `next video` → Swipes to next video.

## 5. Safety & Offline/Background Controls
- [ ] Attempt `type secret123` while a password field is focused → Blocked by `SensitiveDataRedactor`.
- [ ] Toggle Background Listen ON → Ongoing notification appears with visible **Stop** button.
- [ ] Tap **Stop** in notification or **Panic Stop** in app → Immediately stops microphone and TTS.
- [ ] Toggle Offline ASR ON → Uses imported Vosk model or Android 12+ on-device recognizer without any API key.
