# SAPNA (सपना) — Your Personal AI Companion

SAPNA is a fully functional, voice-first Android assistant. She understands **Hindi, English and Hinglish**, controls your phone hands-free through voice and an Accessibility Service, and combines an offline rule engine with an online AI model.

This repository contains complete, buildable source code for the Android app.

---

## 1. Feature overview

| Area | What works |
|------|------------|
| **Wake word** | Custom wake word **"Hey Sapna"** (also `सपना`, `Hey सपना`), spotted live from partial speech results. Optional continuous listening. |
| **Power on/off** | A master **SAPNA Power** switch on the Home tab plus a **"Stop SAPNA"** button in the ongoing notification. Turning it off fully stops background listening, TTS and capture — and it stays off across reboots until you switch it back on. |
| **Voice** | Natural female voice by default (male/female selectable), Hindi/English/auto, adjustable pitch & speed, friendly/professional/casual personality. |
| **Hands-free control** | Open/close apps, back/home/recents, scroll, tap by text, type text, volume, brightness, Wi-Fi/Bluetooth (official panels where Android blocks direct toggles), read notifications aloud, lock screen. |
| **WhatsApp** | Open, find contact by name, open chat, write & send messages, read chat aloud, share photos/docs/MP3, voice-message, start calls. Confirms before sending sensitive messages. |
| **YouTube / Music** | Open YouTube & YouTube Music, voice search, play, pause/resume, next/previous, volume. |
| **MP3 player** | Scans local music (MediaStore + folder scan), search by name, play, background playback with notification controls, playlists, share MP3. |
| **File manager** | Browse storage, search, open (PDF/Word/image/video), copy/move/rename, create folders, share, delete (with confirmation). |
| **AI** | OpenAI-compatible chat API for questions, web search, conversation, multi-command sentences, memories, Hindi conversation. Falls back to an offline brain. |
| **Modes** | Automatic **Online** (cloud AI + online STT) / **Offline** (local commands, local MP3, on-device STT) switching, plus a manual "offline only" switch. |
| **UI** | Premium full-screen **POOJA** avatar (animated Canvas 3D-style Indian AI — blinks, sways, and **lip-syncs to the actual speech audio**), animated neon background, live audio waveform, glassmorphism panels, glowing floating bottom nav, Home / Chat / Voice / You tabs, permissions dashboard, memories, journal, battery info. Dark & light themes. |
| **Safety** | Explains every permission, never records secretly, never stores passwords/OTPs, confirms payments/deletions/sensitive messages, global **"Sapna Stop"** emergency stop. |

---

## 2. Tech stack

- **Language:** Kotlin
- **UI:** XML views + ViewBinding, Material 3 (no Compose — keeps APK small)
- **Architecture:** `Application` singleton + service layer + object "engine" modules
- **Async:** Kotlin Coroutines
- **Persistence:** plain SQLite (`SQLiteOpenHelper`) for history / memories / journal / playlists
- **Networking:** OkHttp → OpenAI-compatible `/chat/completions`
- **Speech in:** `SpeechRecognizer` (with `createOnDeviceSpeechRecognizer` for offline on API 31+)
- **Speech out:** Android `TextToSpeech` with voice-selection heuristics
- **Automation:** `AccessibilityService` (+ `GestureDescription`), `NotificationListenerService`
- **Security:** Android Keystore AES/GCM encryption of the API key at rest

---

## 3. Requirements

- **JDK 17** (AGP 8.7 / Gradle do not support newer JDKs)
- **Android SDK** with **Platform 34** and **Build-Tools 34.0.0**
- **Gradle 8.9+** (wrapper or system Gradle; this project was built with Gradle 8.14)
- A device / emulator running **Android 8.0 (API 26)** or newer

`app/build.gradle.kts` targets `compileSdk 34`, `targetSdk 34`, `minSdk 26`.

---

## 4. Build instructions

### 4.1 One-time setup

1. Install JDK 17 and point `JAVA_HOME` at it.
2. Install the Android SDK (command-line tools) and export `ANDROID_HOME`.
3. Create `local.properties` in the project root:

   ```properties
   sdk.dir=/path/to/android-sdk
   ```

4. (Optional) If you are behind a proxy, pass it to Gradle:

   ```
   -Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=8080 \
   -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=8080
   ```

### 4.2 Debug APK (fastest)

```bash
cd Sapna
./gradlew :app:assembleDebug
# output: app/build/outputs/apk/debug/app-debug.apk
```

If you do not have the Gradle wrapper, run the same task with your system Gradle:

```bash
JAVA_HOME=/path/to/jdk17 ANDROID_HOME=/path/to/android-sdk \
  gradle :app:assembleDebug
```

### 4.3 Release APK

```bash
./gradlew :app:assembleRelease
# output: app/build/outputs/apk/release/app-release-unsigned.apk
```

Sign it with your keystore, e.g.:

```bash
keytool -genkeypair -v -keystore sapna.jks -alias sapna -keyalg RSA -keysize 2048 -validity 10000
$ANDROID_HOME/build-tools/34.0.0/apksigner sign \
  --ks sapna.jks --out SAPNA-release.apk app/build/outputs/apk/release/app-release-unsigned.apk
```

### 4.4 Install on a device

```bash
adb install -r SAPNA-debug.apk
```

A prebuilt debug APK is provided at the workspace root as `SAPNA-debug.apk`.

---

## 5. First-run setup (required for full function)

SAPNA asks for each permission **only when needed**, and the **You → Permissions dashboard** shows the live status of every one with a one-tap fix.

1. **Microphone** – for voice commands and the wake word. (Required.)
2. **Accessibility Service** – `Settings → Accessibility → SAPNA` → enable. Needed for tap / type / scroll / navigate / lock.
3. **Notification access** – `Settings → Notifications → Device & app notifications → SAPNA` → allow. Needed to read notifications aloud.
4. **Contacts** – to resolve "Rahul", "Priya", etc. by name.
5. **Notifications** – to show the ongoing listening notification (Android 13+).
6. **Media / storage** – to find your music, photos, videos and files.
7. **Modify system settings** – to change screen brightness.
8. **Disable battery optimisation** – so the wake word keeps working in the background.

### Configure the AI (optional but recommended for online mode)

`You → AI intelligence`. Use the **provider chips** to pick any company, or choose **Custom** to type your own:

| Provider | Base URL | Example model |
|---|---|---|
| OpenAI | `https://api.openai.com/v1` | `gpt-4o-mini` |
| DeepSeek | `https://api.deepseek.com/v1` | `deepseek-chat` |
| Gemini | `https://generativelanguage.googleapis.com/v1beta/openai` | `gemini-1.5-flash` |
| OpenRouter | `https://openrouter.ai/api/v1` | `openai/gpt-4o-mini` |
| Groq | `https://api.groq.com/openai/v1` | `llama-3.3-70b-versatile` |
| Custom | any OpenAI-compatible URL | any model |

- **Base URL** – any OpenAI-compatible endpoint (e.g. the table above)
- **Model** – e.g. `gpt-4o-mini`
- **API key** – stored **encrypted** with the Android Keystore; never written in plain text. After saving, the **status line** and the **"Test AI"** button tell you whether the AI is actually reachable (so you are never left guessing whether the key was accepted).
- **Offline only** – force local operation (no cloud calls). Saving a key automatically turns this off so the AI can run.

Without a key SAPNA still runs: local commands, local music, files and the offline brain all work.

---

## 6. Using SAPNA

1. On the **Home** tab, make sure the **SAPNA Power** switch is **on** (tap it off any time to fully stop background listening — it also turns off from the **"Stop SAPNA"** notification button, and stays off across reboots). Then toggle **Wake word: "Hey Sapna"** (and optionally **Continuous listening**). A foreground notification appears while she listens.
2. Say **"Hey Sapna"**, then your command. Or tap the mic button / type in the **Chat** tab.

### Example commands

```
Hey Sapna, Rahul ko WhatsApp par Hi likh do aur YouTube par mera favourite gaana chala do
Priya ko message bhejo ki main ghar aa raha hoon
Amit ko meri photo bhejo
WhatsApp par Rahul ko call karo
YouTube par Arijit Singh ka gaana chalao
Kesariya song play karo
Agla gaana chalao
Music band karo
Volume 40 karo
Brightness badha do        /  brightness 70 set karo
Instagram kholo            /  camera band karo
Scroll down karo           /  home jao
Kya message aaya?          /  notifications padho
Lock karo
yaad rakho mujhe coffee pasand hai
```

- Multi-command sentences are split on **aur / and / then / phir** and executed in order.
- Sensitive actions (sending messages, sharing files, deleting) ask **"confirm करें?"** first — reply **"haan"** / **"yes"** or **"nahi"**.
- Say **"Sapna Stop"** at any time for an immediate emergency stop.

---

## 7. Online vs Offline

| | Online | Offline |
|---|---|---|
| Cloud AI Q&A / search | ✅ | — |
| Local command parser | ✅ | ✅ |
| Open installed apps | ✅ | ✅ |
| Play local MP3 | ✅ | ✅ |
| Browse / search files | ✅ | ✅ |
| Phone automation | ✅ | ✅ |
| Speech recognition | online engine | on-device engine (API 31+) |

SAPNA checks connectivity automatically (`ModeManager`) and degrades gracefully: if a cloud call fails mid-request she answers from the offline brain. The **Offline only** switch forces local mode.

---

## 8. Privacy & security

- Audio is captured **only** while SAPNA is listening (foreground service with a visible notification) and is never recorded to storage.
- The API key is encrypted at rest via the Android Keystore (AES/GCM).
- Password / OTP / PIN / card / UPI input fields are detected and SAPNA refuses to type into them.
- Wi-Fi/Bluetooth toggles use **official Android settings panels** on modern versions — no security bypasses.
- Payments, deletions and sensitive messages always require confirmation.

---

## 9. Project structure

```
app/src/main/java/com/sapna/assistant/
├── core/         App, Prefs, DB, TTS, SpeechRecognizer, Contacts, Crypto, Notifier
├── ai/           AiClient, CommandParser, LocalBrain, Personality, ModeManager
├── automation/   SapnaAccessibilityService, AppController, SystemController, AutomationController
├── whatsapp/     WhatsAppController, NotificationReaderService
├── media/        MediaScanner, MusicPlayerService, YouTubeController
├── files/        FileManager
├── voice/        SapnaEngine (brain), WakeWordService, BootReceiver
└── ui/           MainActivity, Home/Chat/Voice/You fragments, AvatarView, NeonBackgroundView, WaveformView, ChatAdapter
app/src/main/res/ layouts, drawables, themes, menu, xml (accessibility/service config)
```

---

## 10. Notes & limitations

- Some actions depend on OS/version support (e.g. direct Wi-Fi/Bluetooth toggle). Where Android forbids it, SAPNA opens the official panel and tells you.
- Screen lock, tapping and typing require the Accessibility Service to be enabled.
- Reading notifications requires Notification access.
- A voice trigger only fires while the listening service is enabled; on some OEM ROMs you may need to allow background activity / disable battery optimisation (the **You** tab has a shortcut).
