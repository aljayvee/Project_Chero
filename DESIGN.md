# Design System: Project Chero

<!-- impeccable:design-schema 1 -->

## Visual Direction

**Material You Dynamic Color + Monochrome Fallback (Light & Dark)** (Android Material Design 3, Operate Mode).

Project Chero is designed as a calm, arm's-length hands-free utility instrument for short-video and mini-drama viewing in both daylight and evening home lighting. On Android 12+, Chero derives its color scheme dynamically from the user's wallpaper (`dynamicLightColorScheme` / `dynamicDarkColorScheme`) with an optional monochrome toggle; on Android 8-11 (or when dynamic color is turned off), it uses refined Light (`#FFFFFF` / `#F4F5F7` / `#14161A`) and Dark (`#111318` / `#191C22` / `#F2F4F7`) monochrome schemes. Semantic color is reserved exclusively for live Accessibility service status dots and destructive confirmations.

---

## Color Roles & Semantic Tokens

Source of truth: [CheroTheme.kt](file:///c:/Project_Chero/app/src/main/java/com/chero/autoswipe/ui/theme/CheroTheme.kt)

- **Material 3 Color Roles**: All UI surfaces, text, controls, sheets, and dialogs bind to `MaterialTheme.colorScheme` (`background`, `surface`, `surfaceContainerLow`, `surfaceContainerHigh`, `primary`, `onPrimary`, `secondaryContainer`, `onSecondaryContainer`, `onSurface`, `onSurfaceVariant`, `outline`, `outlineVariant`, `inverseSurface`, `inverseOnSurface`).
- **Live Status Semantic Tokens (`LocalCheroSemanticColors`)**:
  - Light: Active `#15803D`, Ad Timer `#B45309`, Cooldown `#0369A1`, Off / Destructive `#B91C1C`
  - Dark: Active `#4ADE80`, Ad Timer `#FBBF24`, Cooldown `#38BDF8`, Off / Destructive `#F87171`
- **Dynamic Edge-to-Edge Bars**: [MainActivity.kt](file:///c:/Project_Chero/app/src/main/java/com/chero/autoswipe/MainActivity.kt) switches `SystemBarStyle.light` / `SystemBarStyle.dark` live with the resolved theme, paired with `res/values-night/themes.xml` (`#111318` launch background) to prevent white flashes in Dark mode.

### Floating Overlay Pill Exception (Full-Bleed Video Context)
Source of truth: [FloatingOverlayManager.kt](file:///c:/Project_Chero/app/src/main/java/com/chero/autoswipe/service/FloatingOverlayManager.kt)
- Always stays **matte dark** over full-screen video so it never glares during night viewing.
- On Android 12+ with Material You enabled, derives matte dark neutral surfaces (`system_neutral1_900` / `system_neutral2_800`) and dynamic accent primary CTA (`system_accent1_200` fill / `system_accent1_900` ink); falls back to matte charcoal (`#EB14161A` / `#F514161A`) on Android 8-11 or monochrome mode.
- Quick-menu actions and expanded drawer chips enforce `48dp` minimum touch height.

---

## Typography

Source of truth: [CheroTypography.kt](file:///c:/Project_Chero/app/src/main/java/com/chero/autoswipe/ui/theme/CheroTypography.kt)

- **Typeface**: Native Android **Roboto** (`FontFamily.Default`) mapped strictly to Material 3 type roles with `sp` units.
- **Tabular Numerals**: `fontFeatureSettings = "tnum"` (`TabularNumberLarge`, `TabularNumberMedium`, `TabularTimestampStyle`) enforced on swipe counters, rule count badges, slider/stepper readouts, and activity log timestamps.
- **Asymmetric Section Rhythm**: Section headers carry `24dp` top whitespace and `10dp` bottom whitespace to bind headings cleanly to their tonal containers.

---

## Geometry, Motion & Feedback Rules

- **Standard Buttons & Inputs (`ControlCornerShape`)**: `RoundedCornerShape(10.dp)`, `heightIn(min = 48.dp)`, zero drop shadow.
- **Tonal Containers (`ContainerCornerShape`)**: `RoundedCornerShape(12.dp)`, solid `surfaceContainerLow` fill, zero drop shadow, zero nested cards.
- **Chips & Rule Tags (`ChipCornerShape`)**: `RoundedCornerShape(6.dp)`.
- **Bottom Sheets (`SheetCornerShape`)**: `RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)`, solid `surface` fill.
- **Dialogs**: `RoundedCornerShape(16.dp)`, `surfaceContainerHigh` fill.
- **Full Pills (`CircleShape`)**: Restricted strictly to the live status capsule on Home and the draggable floating control pill over video apps.
- **Motion**: Subtle fade-through (`180ms`) between tabs, between a tab and a settings sub-screen, and between settings pages; the Material 3 drawer slide for the settings menu; an animated scroll when jumping to a settings section; and animated expand/collapse on collapsible groups. Fades and the section scroll collapse to `0ms` / an instant jump when Android's `Remove animations` is enabled (`rememberReducedMotionEnabled()`).
- **Undoable Snackbars**: Destructive actions (removing a keyword, deleting a visual target, clearing logs, clearing tap heatmap) surface a Material 3 `Snackbar` with a working one-tap `Undo` action.

---

## Iconography & Asset Provenance

- **UI Icon System**: Curated single-stroke icons from **Lucide Icons** (MIT License, `https://lucide.dev`) converted to native Android Vector Drawables (`app/src/main/res/drawable/ic_lucide_*.xml`, `24dp` viewport, uniform `1.75dp` stroke weight, rounded caps/joins).
- **Adaptive Launcher Icon**: Monochrome geometric double-upward swipe glyph ([ic_launcher_foreground.xml](file:///c:/Project_Chero/app/src/main/res/drawable/ic_launcher_foreground.xml)).
- **Zero Shipping AI Imagery**: Zero AI-generated illustrations or stock assets ship inside the APK.

---

## Screen Topology (Bottom Navigation + Settings Drawer)

Source of truth: [CheroApp.kt](file:///c:/Project_Chero/app/src/main/java/com/chero/autoswipe/ui/CheroApp.kt) and [SettingsSidebar.kt](file:///c:/Project_Chero/app/src/main/java/com/chero/autoswipe/ui/SettingsSidebar.kt)

- **Header**: settings gear (`ic_lucide_settings`, content description `Settings`) + `"Chero"` wordmark at the top left; a labeled `App tour` text button at the top right (a `?` icon was dropped because it read as "help").
- **Bottom navigation (phones, `< 600dp`)**: Material 3 `NavigationBar` with icon + label for **Home**, **Rules** and **Activity**, kept within thumb reach for one-handed use and for users with hand tremors. Selected item uses a `secondaryContainer` indicator; a `1dp` `outlineVariant` divider sits above the bar.
- **Wide / landscape (`>= 600dp`)**: no bottom bar; the gear + wordmark, the three destinations as text buttons, and `App tour` share one top bar.
- **Settings menu (drawer)**: `ModalNavigationDrawer` wrapping the whole `Scaffold`, so it slides in from the left **over the header and status bar**. Opened only by the gear (and the sub-screen title), never by edge swipe, so horizontal sliders and Android's back gesture can't trigger it. Sheet width is `min(304dp, 85%)` with `20dp` end corners. Back closes it first.
- **Menu hierarchy**: `Settings` title -> group labels (`Watching`, `Hands-free`, `Look & sound`, `App`) -> pages with icon, title and a live one-line summary -> sections indented under a `1dp` guide line (the last one stops halfway). `Target apps` sits under `Watching` and opens `TargetAppPickerSheet`.
- **Chevron semantics**: `›` only ever means "open" (`Target apps`); a page's trailing `⌄` shows its sections and turns to `⌃` to hide them; tapping the page row itself opens the page. The open page is highlighted (`secondaryContainer`) and auto-expanded.
- **Settings sub-screens**: choosing a page replaces the header with `SettingsSubScreenTopBar` (`←` back + group label + page title) and hides the bottom bar. On phones the title carries a `⌄` and reopens the menu to switch pages, so the menu control never moves between corners. Choosing a section opens its page and scrolls to it. `←` or system Back returns to the tab underneath. On wide screens the menu stays open as a `288dp` permanent sidebar beside the page.
- **Onboarding**: the tour's last step spotlights the gear (`OnboardingTarget.SETTINGS_CATEGORIES`) over the Home tab.

### Screens

1. **Home ([HomeScreen.kt](file:///c:/Project_Chero/app/src/main/java/com/chero/autoswipe/ui/HomeScreen.kt))**: Two focused states. When Accessibility is off, shows a dedicated progressive 2-step Setup View (Step 1: `Open App Permissions` for Android 13+ restricted settings, Step 2: `Turn On Auto-Swipe`) with compact, content-sized Material buttons and zero background noise. When active, shows a calm 3-section layout: live status capsule + headline + primary Launch / Pause actions -> compact Quick Setup group (`Target apps` opening `TargetAppPickerSheet`, active `Detection mode` opening `DetectionModeSheet`, and `Sleep timer` opening `SleepTimerSheet`) -> 4 de-duplicated everyday `Quick controls` (`Keep screen on`, `Wave hand to swipe` + inline `Test`, `Mute video ads`, `Show floating button`) with concise 1-line subtitles. Telemetry stays dedicated to the `Activity` tab.
2. **Rules ([RulesScreen.kt](file:///c:/Project_Chero/app/src/main/java/com/chero/autoswipe/ui/RulesScreen.kt))**: Lightweight inline view chips (`Teach & visual` | `Keyword rules`) to avoid a second heavy tab bar inside the screen. Houses Never-skip teach prompts, visual ad button targets (with Undo delete), collapsible captured screen text, language packs & JSON backup, per-app scope chips, and 6 collapsible keyword rule groups (with Undo removal).
3. **Activity ([ActivityScreen.kt](file:///c:/Project_Chero/app/src/main/java/com/chero/autoswipe/ui/ActivityScreen.kt))**: Real 7-day skip breakdown chart & trigger summary -> Tap Heatmap summary card (with Undo clear) -> scannable live Detection Activity Log (with Undo clear).
4. **Settings ([SettingsScreen.kt](file:///c:/Project_Chero/app/src/main/java/com/chero/autoswipe/ui/SettingsScreen.kt))**: Not a tab. Seven pages reached from the settings menu, each a full-screen sub-screen: `Detection & timing`, `Wave & floating button`, `Assistive controls`, `Appearance`, `Audio & feedback`, `System & setup`, `About & legal`. Each page emits one list item per section (`SettingsCategory.sections`), so a menu section maps directly to a scroll index.
