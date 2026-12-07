# Project Chero

**A free, hands-free controller for short-video and short-drama apps on Android.**

Watching mini-dramas while you cook, wash clothes or clean means stopping every few minutes to swipe: when an episode ends, when an ad timer runs out, when a Skip button appears. **Chero** does those swipes for you. It reads what's on screen, moves to the next video at the right moment, and lets you wave your hand over the phone when you want to control it yourself.

Chero is free. It has no ads, no accounts and no in-app purchases, and it doesn't request internet access. Everything runs on your phone.

<p align="center">
  <img src="docs/screenshots/home.png" width="250" alt="Chero Home screen: status, Turn On Auto-Swipe button, target apps, detection mode, skip counters and quick controls, with Home, Rules and Activity in the bottom bar">
  &nbsp;
  <img src="docs/screenshots/settings-menu.png" width="250" alt="Settings menu sliding in from the left, grouped into Watching, Hands-free, Look &amp; sound and App, with a summary under each page">
  &nbsp;
  <img src="docs/screenshots/hand-gestures.png" width="250" alt="Assistive controls page open at Hand-gesture control: gesture switch, on-demand camera wake, response speed and gesture actions">
</p>
<p align="center"><sub>Home · Settings menu · Hand-gesture settings</sub></p>

## What it does

- **Goes to the next episode on its own**: notices when an episode finishes or starts looping and moves on, tapping **Next Episode** when the app shows one.
- **Gets past interruptions**: waits for ad countdowns (`15s` → `1s`, `Swipe up in 5s`) to finish and swipes on, or taps **Skip** / **Close** once it is allowed.
- **Wave to control**: one wave over the top of the phone swipes to the next video; two waves pause or resume. No need to touch the screen with wet or busy hands.
- **Never skips what you're watching**: holds at paywall and coin-unlock screens, pauses while you're typing or reading comments, and waits a cooldown after every swipe so it can't skip two videos at once. Add show titles, creator names or tags to **Words that never skip** and Chero won't swipe or tap while they're on screen.
- **Undo a wrong skip**: for a few seconds after Chero swipes past something, the floating button shows **Undo**. Tap it to go back. Chero then waits until you swipe on yourself. After an undo it offers **Never skip…**, which opens Chero with suggested words from that video so it isn't skipped again.
- **Sleep timer**: on the Home tab, pick 15 min, 30 min, 1 h or 90 min. When the time is up, Chero pauses itself and, on Android 9 and newer, can lock the screen, because video apps otherwise keep it on all night.
- **Quick Settings tile**: pause or resume Chero from the notification shade. Add it with **Settings** (gear) → **System & setup** → **Add to Quick Settings**.
- **Floating button**: a small draggable button over your video app. Its menu has **Pause Auto-Swipe**, **Swipe Now**, **Undo Last Skip**, **Never Skip This…**, the **Auto-Next Episode** switch, **Save Ad Text** and **Open Chero**. It fades while you watch. It uses `TYPE_ACCESSIBILITY_OVERLAY`, so no extra "Draw over other apps" permission is needed.

### Works with

TikTok (Global, Asia/SEA, TikTok Lite, Douyin) by default. Presets are included for DramaBox, ReelShort, ShortMax, GoodShort, FlickReels, YouTube, Instagram and Facebook, and you can add any other installed app.

### Modes

| Mode | What it does |
|---|---|
| **Auto-Detect Ads** (default) | Only moves past ads and timers; never interrupts normal videos. |
| **Ads + Auto-Next Episode** | Also moves on when a drama episode finishes or loops. Choose **Fast**, **Balanced** or **Safe** detection speed. |
| **Timed Swipe** | Swipes every 10–180 seconds, for apps where detection doesn't work. |

### How it reads the screen

1. **Accessibility text** (instant, low battery): reads labels, buttons and playback progress that the app exposes.
2. **On-device OCR backup** (Android 11+, optional): reads timers drawn directly on the video with Google ML Kit's on-device model.
3. **Visual backup for episode ends** (Android 11+): spots a frozen last frame or an episode looping back to its opening.

### Teach it new phrases

Apps change their wording and use many languages. Tap **Save Ad Text** on the floating button while the screen you want is showing, then open **Rules** → **Teach & visual** in Chero, expand **Captured screen text** and turn any saved phrase into a rule with one tap. You can also type words yourself under **Rules** → **Keyword rules**.

- **Language packs**: ready-made words for Tagalog/Filipino, Indonesian/Malay, Vietnamese, Thai, Chinese and Spanish.
- **Rules for each app**: under **Rules for**, pick an app to give it words of its own, or tap a word from the all-apps list to turn it off in that app only. All versions of TikTok share one set of rules. **Reset *app* rules** puts an app back to the all-apps words.
- **Backup**: **Export** saves all your rules, including each app's, to a file; **Import** merges or replaces them from one.

### Recent activity

The **Activity** tab lists what Chero did and why: each skip, pause and sleep-timer event. The list survives restarts of the app or the phone and keeps the newest 60 entries from the past week. It is stored only on your phone, outside Android's cloud backup. **Clear** deletes it.

### Comfort options

Keep the screen awake while watching, a soft chime and vibration on each swipe, and adjustable swipe speed and swipe path for different phones.

## Finding your way around

- **Bottom bar**: **Home**, **Rules** and **Activity**, within thumb reach. On tablets and in landscape they sit in the top header instead.
- **Settings**: tap the gear next to **Chero** at the top left. A menu slides in from the left, grouped into **Watching**, **Hands-free**, **Look & sound** and **App**. Each page shows a one-line summary of its current settings.
  - Tap a page to open it full screen.
  - Tap **⌄** beside a page to list its sections, then tap a section to jump straight to it.
  - **Target apps** (with **›**) opens the app picker.
- **Inside a settings page**: **←** or your phone's Back button returns to the tab you came from. Tap the page name (with **⌄**) to reopen the menu and switch pages. On tablets the menu stays open beside the page.
- **App tour**: the button at the top right replays the 5-step tour.

## Install

1. Get the APK (build it yourself below, or from whoever shared it with you) and install it. You can transfer it with LocalSend, USB, or `adb install <file>.apk`.
2. Open **Chero** and tap **Turn On Auto-Swipe**.
3. Go to **Installed apps** → **Chero Auto-Swipe** → turn **ON**.
   - **Android 13 and newer:** if the switch is greyed out with *"Restricted setting"*, tap **Open App Permissions** inside Chero → tap the top-right `⋮` menu → **Allow restricted settings**, then go back to Accessibility Settings and turn on **Chero Auto-Swipe**.
4. Optional: turn on **Wave hand to swipe** on the Home tab, and set a sleep timer if you're watching in bed.
5. Tap **Open TikTok** (or your chosen app), prop up your phone, and keep watching.

### Why Chero needs Accessibility

Android's Accessibility service is the only way an app can read what's on screen in another app and perform a swipe or tap there. Chero uses it only inside the apps you've chosen (unless you turn on **Work in other apps too**), keeps everything on your device, and has no internet access to send anything anywhere.

## Building from source

```powershell
# Run unit tests and build a debug APK
.\gradlew.bat testDebugUnitTest assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

To build a signed release APK for sharing, add a `keystore.properties` file (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) to the project root and run:

```powershell
.\gradlew.bat assembleRelease
```

The release APK is written to `app/build/outputs/apk/release/`.

## Note

Chero isn't affiliated with TikTok or any other app it works with. It automates swipes and taps you could make yourself; check each app's terms if that matters to you.

## Developer

Chero is developed by **Aljayvee Versola**. For questions, feedback or bug reports, email [aljayveeversola@gmail.com](mailto:aljayveeversola@gmail.com). In the app, **Settings** (gear) → **About & legal** → **Contact the developer** opens an email with the app version in the subject.
