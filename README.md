# VoicePilot Local

**VoicePilot Local** is a 100% deterministic, rule-based local voice command and Android accessibility automation app built in Kotlin and Jetpack Compose (`minSdk = 26`, `targetSdk = 36`) for personal/sideloaded use.

> **Zero AI / Zero LLM / Zero Remote Servers:** VoicePilot Local does **not** use any LLM, AI model, API key, OpenAI, Anthropic, Gemini, OpenRouter, or external cloud AI backend. Every command is parsed locally using normalization, filler stripping, editable synonym/alias rules, compiled `commands.json` templates, and Levenshtein fuzzy matching.

---

## Architecture Overview

- **Deterministic Parser (`com.example.parser`)**:
  - Normalizes transcripts (lowercases, trims, strips punctuation and filler words like `"please"`, `"hey"`, `"can you"`).
  - Expands user-editable aliases stored in Room (`COMMAND`, `APP`, `CONTACT`).
  - Matches patterns from `app/src/main/assets/commands.json` (51 starter commands) with typed slots: `{app_name}`, `{contact_name}`, `{phone_number}`, `{message_text}`, `{comment_text}`, `{direction}`, `{amount}`, `{duration}`, `{query}`, `{media_action}`.
  - Supports explicit chaining via `"then"` / `"and then"` (maximum 3 steps).
  - Runs Levenshtein edit distance on installed apps and contacts; asks `"Did you mean X?"` for low-confidence matches.
  - Recognizes global control words (`"stop"`, `"cancel"`, `"abort"`, `"never mind"`, `"confirm"`, `"yes"`, `"send"`, `"post"`).
- **Android Actions (`com.example.actions`)**:
  - Launches installed apps via `PackageManager`.
  - Official intents for URLs, Settings, Calls (`CALL_PHONE` / `ACTION_DIAL`), SMS (`SmsManager`), WhatsApp/Telegram drafts, Timers, Alarms, Calendar events.
  - `VoicePilotAccessibilityService`: reads sanitized visible screen nodes, taps/long-presses by text or content description, scrolls/swipes, types into non-password fields, clears text, presses Enter, and runs deterministic Instagram and TikTok navigation/drafting helpers.
  - `VoicePilotNotificationListenerService`: summarizes active notifications on request with sensitive OTP/card/banking redaction.
- **Voice & Background Listening (`com.example.voice`, `com.example.service`)**:
  - Push-to-Talk via Android `SpeechRecognizer` (or Android 12+ `createOnDeviceSpeechRecognizer`, or local **Vosk** offline ASR with zero API keys).
  - Wake-phrase-gated foreground service (`VoicePilotForegroundService`) with a persistent ongoing notification and an explicit **Stop** button.
  - Local `TextToSpeech` template replies with configurable speed/voice.
- **Safety Guards (`com.example.safety`)**:
  - Never types into or reads password, payment, banking, or security fields.
  - Redacts OTPs, card numbers, passwords, and private keys before speaking or logging.
  - Treats screen content and notifications as strictly untrusted (never parsed as commands).
  - Requires explicit confirmation before sending SMS/WhatsApp/Telegram/DM, posting comments, placing calls (unless `"call now"`), tapping Post/Send, liking, following/unfollowing, or deleting data.

---

## Build & Sideload Installation

1. **Prerequisites**: Android Studio (or JDK 17+ and Android SDK 36), Android device running Android 8.0 (`API 26`) or higher.
2. **Build Debug APK**:
   ```bash
   ./gradlew :app:assembleDebug
   ```
   Output APK: `app/build/outputs/apk/debug/app-debug.apk`.
3. **Sideload onto Device**:
   ```bash
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
   *(Personal/sideloaded distribution: this app is not designed around Google Play AccessibilityService policy approval.)*

---

## Permissions & Onboarding Setup

On first launch, VoicePilot Local presents an explicit disclosure & onboarding flow:

1. **Microphone (`RECORD_AUDIO`)**: Needed for Push-to-Talk and foreground wake-word listening.
2. **Accessibility Control (`VoicePilotAccessibilityService`)**:
   - Tap **Open Settings** in Onboarding → Installed Apps → **VoicePilot Local Control** → Enable.
   - *(On Android 13+ sideloaded APKs, if Accessibility is grayed out as "Restricted setting", open Android App Info for VoicePilot Local → 3-dot menu → **Allow restricted settings**, then return to Accessibility Settings.)*
3. **Notification Listener (`VoicePilotNotificationListenerService`)**:
   - Tap **Listener Settings** in Onboarding → Enable **VoicePilot Notification Reader**.
4. **Phone (`CALL_PHONE`), SMS (`SEND_SMS`), Contacts (`READ_CONTACTS`), Post Notifications (`POST_NOTIFICATIONS`)**:
   - Grant via the runtime permission button in Onboarding.

---

## Speech Recognition & Offline ASR Notes

- **Default Mode (`SpeechRecognizer`)**: Uses the device's default Android speech recognition service, which on most phones routes audio to Google or OEM speech services.
- **Offline ASR Mode (No API Key Required)**:
  1. **Vosk Local Offline ASR**: Download an unpacked Vosk model (e.g. `vosk-model-small-en-us-0.15`), extract it on your device, open **Settings → Import Unpacked Vosk Model Folder**, select the extracted folder, and toggle **Offline ASR Mode** on.
  2. **Android 12+ On-Device Recognizer**: On supported Android 12+ (`API 31+`) devices, if no Vosk model is imported, toggling **Offline ASR Mode** automatically selects `SpeechRecognizer.createOnDeviceSpeechRecognizer()`.

---

## Background Listening Trade-offs

- Background listening runs inside `VoicePilotForegroundService` (`foregroundServiceType="microphone"`) with a **permanent visible notification and Stop button**. It never records silently.
- Commands in background mode are gated by your configurable wake phrase (default: `"hey pilot"`), except when confirming/cancelling an active prompt.
- **Battery & Timeout Trade-offs**: Continuous recognizer cycling keeps the microphone hardware active, noticeably increasing battery consumption. Android `SpeechRecognizer` also enforces OS-level silence/session timeouts (~5–15 seconds per cycle), causing brief gaps while the service restarts the recognizer loop.

---

## Verification Test Checklist

See `TEST_CHECKLIST.md` (and the interactive checklist in the app's **Settings** tab). Key verification phrases:

- `open Spotify`
- `play`
- `next`
- `scroll down twice`
- `type this in Notes`
- `text John I'm late` *(must read back and wait for `send`/`confirm` or `cancel`)*
- `call Mom` *(must ask confirmation)* / `call now Mom` *(places call directly)*
- `set a timer for 10 minutes`
- `open Instagram` → `search john` → `open latest post` → `comment nice setup` → `confirm`
- `open TikTok` → `next video` → `open comments` → `comment awesome` → `cancel`
- `read notifications` *(must redact OTPs/card numbers)*

---

## Honest Limitations

1. **Configured Commands Only**: VoicePilot Local does not use an LLM and cannot understand arbitrary conversational phrasing outside `commands.json` patterns and your configured aliases.
2. **Third-Party App UI Fragility**: Instagram and TikTok automation relies on Accessibility node labels and screen gestures. Updates to Instagram or TikTok UI hierarchies or localization can break automated taps/comment flows.
3. **Background Listening Battery & OS Limits**: Keeping the foreground microphone listener running drains battery faster and is subject to Android `SpeechRecognizer` silence timeouts and OEM background restrictions.
4. **Offline ASR Accuracy / Model Size**: Vosk requires importing an unpacked offline acoustic model (~40–50 MB) or relying on Android 12+ on-device speech packs; recognition accuracy in noisy environments may be lower than cloud ASR.
5. **Android-Only Cross-App Control**: Universal cross-app Accessibility automation is only possible on Android; iOS does not permit third-party apps to read or tap across arbitrary third-party apps.
