---
version: 1
slug: "n-java-com-chero-autoswipe-ui-cheroapp-kt-e8d46ccd"
primary_target: "app/src/main/java/com/chero/autoswipe/ui/CheroApp.kt"
related_targets: []
---

# Surface Brief: Project Chero Android App

- **Scope & Mode**: Native Android Jetpack Compose 3-tab utility (`Home`, `Rules & Log`, `Settings`) + WindowManager floating overlay pill. Mode: `Operate`.
- **Audience & Job**: Hands-free TikTok CDrama viewers doing chores who need instant glanceable confirmation that Chero is active, 1-tap TikTok launch, quick chore toggles, and fast rule inspection.
- **Approved Comp**: `.impeccable/mocks/comp-a.jpg` (Composition A: Open Typographic Band + Tonal Toggles).

## Direction contract

- **THESIS**: Replace dark-neon SaaS card fatigue with an open, pure monochrome white Android instrument where typography, whitespace, and one semantic status dot carry all hierarchy. Refuses stacked bordered cards, hero-metric neon stat grids, sparkle tip cards, and pill-shaped action buttons.
- **OWN-WORLD**: `#FFFFFF` canvas, `#F4F5F7` single tonal surface layer, `#14161A` primary ink and primary CTA (`10dp` corners), `#555B66` secondary ink, native Android Roboto with tabular numerals (`tnum`), and uniform `1.75dp` MIT-licensed Lucide single-stroke vector drawables. Zero decorative accent color; semantic color restricted solely to the live service dot (`#15803D` active, `#B45309` timer, `#0369A1` cooldown, `#B91C1C` off).
- **STORY**: In under one second at arm's length, the user sees the live status dot and headline, taps the single solid `Open TikTok` button (or `Enable Accessibility` when off), reads honest local swipe telemetry, and toggles chore essentials without visual noise.
- **FIRST VIEWPORT**: Edge-to-edge light status bar -> typography-first `"Chero"` header with right-aligned mode label -> borderless white status band (`ACTIVE` capsule, `"Ready for TikTok"` heading, detail line, asymmetric solid `Open TikTok` + outlined `Pause` row) -> borderless 3-column inline telemetry strip (`Swipes today` | `Total swipes` | `Scanner`) -> `"Chores Mode"` heading over one flat `#F4F5F7` (`12dp`) container holding 5 clean toggle rows with zero dividers -> flat `#FFFFFF` 3-tab bottom bar.
- **FORM**: Grounded candidate 7 (Pure Monochrome Swiss-Android Utility Instrument), seed key `2e0fbf1e`, approved via `.impeccable/mocks/comp-a.jpg`.
- **FINISH**: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, DESIGN.md, and every shipping raster carrying its provenance
