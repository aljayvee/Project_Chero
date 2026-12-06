# Design System: Project Chero

<!-- impeccable:design-schema 1 -->

## Visual Direction

**Pure Monochrome on White** (Android Material Design 3, Operate Mode, seed key `2e0fbf1e`, approved reference `.impeccable/mocks/comp-a.jpg`).

Project Chero is designed as a calm, arm's-length utility instrument rather than a decorative dark-neon dashboard. Hierarchy comes from native Android Roboto scale, whitespace rhythm, and a single tinted neutral tonal layer. Decorative color is completely absent; semantic color is reserved exclusively for the live Accessibility service status dot.

---

## Color Tokens

Source of truth: [CheroTheme.kt](file:///C:/Project_Chero/app/src/main/java/com/chero/autoswipe/ui/theme/CheroTheme.kt)

| Role | Token | Hex | Contrast / Usage |
|---|---|---|---|
| Canvas | `CheroBg` | `#FFFFFF` | Primary app background, `TopAppBar`, `NavigationBar`, `windowBackground` |
| Tonal Layer | `CheroSurface` | `#F4F5F7` | Grouped toggle containers, segmented track, live status capsule, collapsible rule groups |
| Elevated Tonal | `CheroSurfaceHigh` | `#EBEEF2` | Active bottom-nav pill indicator, rule count badge |
| Subtle Hairline | `CheroOutline` | `#E4E7EC` | Navigation top divider, vertical telemetry hairlines, chip borders |
| Control Border | `CheroOutlineStrong` | `#D0D5DD` | Outlined secondary buttons, text field borders, inspector action tags |
| Primary Ink & CTA | `CheroInkPrimary` | `#14161A` | Headings, primary copy, solid primary button fill (`onPrimary = #FFFFFF`), active switches/sliders |
| Secondary Ink | `CheroInkSecondary` | `#555B66` | Descriptions, metadata, inactive nav items (6.8:1 contrast on `#FFFFFF`) |
| Muted Ink | `CheroInkMuted` | `#6B7280` | Placeholders, disabled labels, routine log timestamps (4.8:1 contrast on `#FFFFFF`) |
| Semantic: Active | `StatusActive` | `#15803D` | Live dot when `WATCHING` or `READY` |
| Semantic: Ad Timer | `StatusTimer` | `#B45309` | Live dot when `COUNTDOWN_ACTIVE` or `SETTLING` |
| Semantic: Cooldown | `StatusCooldown` | `#0369A1` | Live dot when `COOLDOWN` |
| Semantic: Off / Destructive | `StatusOff` | `#B91C1C` | Live dot when `SERVICE_OFF` and destructive reset confirmation text |

### Floating Overlay Pill Exception (TikTok Full-Bleed Video Context)
Source of truth: [FloatingOverlayManager.kt](file:///C:/Project_Chero/app/src/main/java/com/chero/autoswipe/service/FloatingOverlayManager.kt)
- Matte dark charcoal (`#EB14161A` pill, `#F214161A` action drawer, `1dp` `#2EFFFFFF` border) so it never glares during dark or night CDrama viewing on TikTok.
- Drawer actions use crisp monochrome `#F8FAFC` / `#CBD5E1` ink with Lucide vector icons; semantic color stays restricted to the live status dot (`#22C55E`, `#F59E0B`, `#38BDF8`, `#94A3B8`).

---

## Typography

Source of truth: [CheroTypography.kt](file:///C:/Project_Chero/app/src/main/java/com/chero/autoswipe/ui/theme/CheroTypography.kt)

- **Typeface**: Native Android **Roboto** (`FontFamily.Default`).
- **Tabular Numerals**: `fontFeatureSettings = "tnum"` (`TabularNumberLarge`, `TabularNumberMedium`, `TabularTimestampStyle`) enforced on swipe counters, rule count badges, slider value readouts, and `HH:mm:ss` activity log timestamps.
- **Asymmetric Section Rhythm**: Section headers carry `24dp`-`28dp` top whitespace and `10dp`-`12dp` bottom whitespace to bind each heading cleanly to its content without divider clutter.

---

## Geometry & Surface Rules

- **Standard Buttons & Inputs (`ControlCornerShape`)**: `RoundedCornerShape(10.dp)`, `heightIn(min = 48.dp)`, zero drop shadow.
- **Tonal Containers (`ContainerCornerShape`)**: `RoundedCornerShape(12.dp)`, solid `#F4F5F7` fill, zero border, zero drop shadow, zero nested cards.
- **Chips & Rule Tags (`ChipCornerShape`)**: `RoundedCornerShape(6.dp)`, `#FFFFFF` fill with `1dp` border.
- **Dialogs**: `RoundedCornerShape(16.dp)`, solid `#FFFFFF` container.
- **Full Pills (`CircleShape`)**: Restricted solely to the compact live status capsule on Home and the draggable floating control pill over TikTok.

---

## Iconography & Asset Provenance

- **UI Icon System**: 16 authentic single-stroke icons fetched online from **Lucide Icons** (MIT License, `https://lucide.dev`) and converted to native Android Vector Drawables (`app/src/main/res/drawable/ic_lucide_*.xml`, `24dp` viewport, uniform `1.75dp` stroke weight, rounded caps/joins).
- **Adaptive Launcher Icon**: Monochrome `#FAFAFB` background ([ic_launcher_background.xml](file:///C:/Project_Chero/app/src/main/res/drawable/ic_launcher_background.xml)) paired with an architectural `#14161A` / `#555B66` double-upward swipe glyph ([ic_launcher_foreground.xml](file:///C:/Project_Chero/app/src/main/res/drawable/ic_launcher_foreground.xml)).
- **Unused Bloat Removed**: `material-icons-extended` removed from `app/build.gradle.kts`.
- **Zero Shipping AI Imagery**: Reference comps in `.impeccable/mocks/` are design-only workspace artifacts and are never bundled into the APK.

---

## Screen Topology

1. **Home ([HomeScreen.kt](file:///C:/Project_Chero/app/src/main/java/com/chero/autoswipe/ui/HomeScreen.kt))**: Typography-first `"Chero"` header -> borderless white live status band with asymmetric CTA row (`Open TikTok` primary + `Pause`/`Resume` secondary, or `Open Accessibility Settings` when off) -> conditional Android 13+ sideload setup helper -> borderless 3-column inline telemetry strip -> single flat `#F4F5F7` `"Chores Mode"` toggle container with zero per-row dividers.
2. **Rules & Log ([RulesAndLogScreen.kt](file:///C:/Project_Chero/app/src/main/java/com/chero/autoswipe/ui/RulesAndLogScreen.kt))**: Pinned 2-segment switcher (`Live Log & Inspector` | `Keyword Rules`). Segment 1 surfaces captured TikTok nodes with monochrome one-tap rule tags and the dense live `Detection Activity Log`; Segment 2 houses the 4 collapsible rule groups (`Clickable Skip / Close Buttons`, `Instant-Skip Ad Badges`, `Ready-to-Swipe Cues`, `Ad Indicator Keywords`).
3. **Settings ([SettingsScreen.kt](file:///C:/Project_Chero/app/src/main/java/com/chero/autoswipe/ui/SettingsScreen.kt))**: Clean 2-segment `Detection Mode` switcher -> flat `Swipe Timing & Feel` slider group + `Test Swipe Gesture Now` -> flat `Behavior & Safety` toggle group -> isolated `Reset All Settings & Keywords` action protected by an `AlertDialog` confirmation.
