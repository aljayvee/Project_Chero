# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users

Android users who watch vertical short-form video, mainly CDrama / mini-drama episodes, while their hands are busy or wet: washing clothes, cooking, cleaning, eating, folding laundry, exercising. The phone is usually propped on a stand or counter at arm's length. The same need applies to anyone who finds repeated swiping and tapping tiring or difficult.

They open Chero briefly to check it is on, open their video app, or adjust a setting, then expect it to stay out of the way.

## Product Purpose

Let people keep watching short videos without touching the phone. Chero is a hands-free controller for vertical video apps. It moves the feed forward at the right moment, and lets the user control it with a hand wave when they want to.

It handles every point where viewing stops and waits for a swipe or tap:

- **Episode ends**: detects a finished or looping episode and goes to the next one, tapping a "Next Episode" button when there is one.
- **Interruptions**: waits out ad countdowns (`15s` → `1s`, `Swipe up in 5s`), then swipes on, or taps Skip / Close once it is allowed.
- **Wave control**: a single wave over the proximity sensor swipes to the next video, and a double wave pauses or resumes.
- **Safety stops**: holds at paywall / coin-unlock / VIP screens, pauses while the user is typing or reading comments, and keeps a cooldown so it never skips an episode the user hasn't watched.

## Positioning

A free, offline, hands-free controller for short-video and short-drama apps. It is not sold, has no ads, no accounts and no in-app purchases, and does not request internet access. Everything, including optional OCR via Google ML Kit's on-device model, runs on the phone.

Its main ideas: video apps already know when a viewer should move on, so Chero reads the screen and does that swipe for them; and when the user wants control, a hand wave works where a wet or busy hand can't touch the screen.

## Operating Context

- Used indoors in daylight or evening home lighting while doing chores; phone is often propped up on a stand or counter at arm's length.
- Main app is opened briefly for setup, rule inspection and quick toggles before jumping into the video app.
- During playback only the draggable floating control pill (`TYPE_ACCESSIBILITY_OVERLAY`) stays on screen, fading during normal viewing so it never distracts from full-bleed video.
- Shared free as a sideloaded APK on Android 8.0+ (minSdk 26, targetSdk 35). Android 13/14/15 requires guiding users through App Info → Allow restricted settings before enabling Accessibility.

## Capabilities and Constraints

- Tech stack: Native Android (Kotlin, Jetpack Compose, Material Design 3, ML Kit Text Recognition).
- Target apps: TikTok (Global, Asia/SEA, Lite, Douyin) by default; presets for DramaBox, ReelShort, ShortMax, GoodShort, FlickReels, YouTube, Instagram and Facebook; any installed app can be added from the target app picker.
- Three modes: **Auto-Detect Ads** (default), **Ads + Auto-Next Episode**, and **Timed Swipe** (fixed 10–180 s interval).
- Episode-end detection is layered: Accessibility cues ("Next Episode", "Replay"), SeekBar / playback clock completion, then an Android 11+ visual backup (frozen frame and opening-frame loop detection). Three sensitivity presets: Fast, Balanced, Safe.
- Hands-free input: proximity-sensor wave gestures (single wave = swipe, double wave = pause/resume), plus the floating pill (Pause/Resume, Swipe Now, Capture Text, Open Chero).
- Screen reading: instant Accessibility Tree parsing plus optional Android 11+ on-device OCR backup.
- Teachability: a live on-screen text inspector adds new phrases in one tap. User-editable keyword lists: `skipButtonKeywords`, `instantAdBadges`, `readyKeywords`, `adKeywords`, `episodeEndKeywords`, `neverSkipKeywords`. Regional rule packs (Tagalog/Filipino, Indonesian/Malay, Vietnamese, Thai, Chinese, Spanish) and rule backup import/export are included.
- Comfort: keep screen awake, optional soft chime and vibration on each action, swipe speed and swipe path calibration.
- App structure: three everyday destinations in a bottom bar (**Home** for status and quick controls, **Rules** for teaching and keywords, **Activity** for the log and skip stats). Every setting lives in one left-side **Settings** menu (gear at the top left), grouped into Watching, Hands-free, Look & sound and App, with a live summary under each page. Pages open as full-screen sub-screens with a back arrow, and a page's sections can be jumped to straight from the menu. A labeled **App tour** button replays the 5-step tour.
- All data and telemetry stay strictly local on device; never fabricate metrics, counters or remote claims.
- Zero AI-generated images or stock illustrations may ship inside the APK.

## Brand Commitments

- App name: **Chero** (Project Chero).
- Free to use and share. No pricing, upsell, "Pro" tier or donation nag may appear in the app.
- Visual direction pinned by user: **Material You Dynamic Color + First-Class Light & Dark Monochrome Fallback** (wallpaper-derived Material 3 schemes on Android 12+ with monochrome toggle; clean Light `#FFFFFF`/`#F4F5F7`/`#14161A` and Dark `#111318`/`#191C22`/`#F2F4F7` fallbacks on Android 8-11; semantic color reserved for live service status dots: Active green, Ad Timer amber, Cooldown blue, Service Off red) with a 3-destination **bottom navigation bar** (Home, Rules, Activity) and a **left settings drawer** opened from a gear beside the "Chero" wordmark.
- Typography pinned by user: Native Android **Roboto** system stack with strict Material 3 type scale and tabular numerals (`tnum`).
- Iconography pinned by user: Curated MIT-licensed **Lucide Icons** converted to native Android Vector Drawables (`res/drawable/ic_lucide_*.xml`), plus a clean monochrome geometric adaptive launcher icon.
- Floating overlay pill over video apps: Matte dark Material You surface (charcoal fallback) so it never glares over full-screen playback.

## Evidence on Hand

- Existing working Android codebase (`app/src/main/java/com/chero/autoswipe/`), including `CheroRepository`, `AdCountdownStateMachine`, `CountdownParser`, `EpisodeEndDetector`, `ProximityWaveDetector`, `CheroAccessibilityService`, `OcrFallbackScanner`, `VideoFrameSampler` and `FloatingOverlayManager`.
- Unit test suite (`AdCountdownStateMachineTest`, `CountdownParserTest`, `EpisodeEndDetectorTest`, `ProximityWaveDetectorTest`, `VideoFrameFingerprintTest`, `FloatingPillPolicyTest`, `OcrOverlayFilterTest`, `RulePackAndSerializerTest`, `SkipMetricsTrackerTest`, `DeviceMemoryProfileTest`, `OnboardingStateTest`).
- Real runtime metrics available from `CheroRuntimeState` (`swipesToday`, `totalSwipes`, `lastScanSource`, `phase`, `remainingSeconds`, `statusDetail`) and `SkipBreakdownSnapshot` (per-trigger counts and last 7 days).
- No marketing testimonials or cloud telemetry exist; none may be invented.

## Product Principles

1. **Hands Stay Free**: Every routine step of watching (next episode, getting past an interruption, pausing) must work without touching the screen.
2. **Glanceable Status First**: Live service readiness and the single next action must be unmistakable from arm's length in under one second.
3. **Never Skip What You Came For**: When unsure, wait. Cooldowns, paywall holds and interaction pauses protect the episode the user is watching.
4. **Operate Quietly, Never Shout**: The utility disappears behind the video; calm monochrome hierarchy replaces decorative chrome.
5. **One-Tap Recovery & Teachability**: Both Android restricted-settings onboarding and unknown on-screen phrases must have direct, self-explanatory recovery paths.
6. **Honest Local Telemetry**: Every number, badge and log line reflects real on-device state.

## Accessibility & Inclusion

- Hands-free operation is itself an inclusion feature: wave control and automatic advancing help people with limited hand mobility, fatigue or tremor, not only people doing chores.
- WCAG 2.2 AA contrast (>= 4.5:1 for all body/metadata ink on white and tonal surfaces).
- Minimum `48 x 48 dp` touch targets on all interactive buttons, switches, chips and inspector actions.
- Everyday navigation sits in the bottom bar, within thumb reach for one-handed use and for people with tremor; the settings drawer opens only from its button, never from an edge swipe that could fire by accident.
- Controls say what they do: the settings gear is announced as "Settings", the tour button is labeled "App tour" rather than a `?` icon, and in the settings menu `›` always means "open" while `⌄` / `⌃` show and hide sections.
- Respect Android system `font_scale` (verified at `1.3x`) and `Remove animations` preference.
- Proper edge-to-edge window insets with dark system status/navigation bar icons (`SystemBarStyle.light`) on the white canvas.
