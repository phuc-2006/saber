---
name: android-notewise-design-system
description: Native Android Jetpack Compose Material 3 Design System for Saber, modeled after Notewise v4.3.1's floating-pill/capsule aesthetic, cool light surface ladder, True OLED Dark mode, editorial typography, zero-reflow popovers, and interruptible spring motion. Use whenever building or refining any UI screen, component, theme, dialog, or animation in saber-android/.
---
# Saber Native Android Design System (Notewise-Inspired M3)

Apply this specification across all Jetpack Compose UI in `saber-android/` to keep the app visually refined, cohesive, and 120fps fluid across Android phones, tablets, and foldables.

## 1. Color System & Surface Hierarchy
- **Primary Brand Accent**: Cobalt Blue `#358DF1` (Light) / `#5D9EFF` (Dark). Provide an optional user toggle for Material You Dynamic Color on Android 12+ (`dynamicLightColorScheme` / `dynamicDarkColorScheme`), defaulting to the curated Saber Cobalt palette.
- **Light Mode Surface Ladder (Cool Tinted Neutrals — never harsh flat gray)**:
  - `background`: `#FFFFFF`
  - `surfaceContainerLowest`: `#FFFFFF`
  - `surfaceContainerLow`: `#F4F4F9` (Sidebar / Workspace backdrop)
  - `surfaceContainer`: `#EEEDF4` (Cards / Pills)
  - `surfaceContainerHigh`: `#EDF5FF` (Active containers / Popovers)
  - `surfaceContainerHighest`: `#E6F0FD` (Pressed / Selected states)
  - `outlineVariant`: `#EAEAF0` (Hairline 0.75dp borders)
- **True OLED Dark Mode Surface Ladder**:
  - `background`: `#000000` (True black canvas surround for OLED battery & focus)
  - `surface`: `#14161A`
  - `surfaceContainerLowest`: `#1A1D22`
  - `surfaceContainerLow`: `#20242B`
  - `surfaceContainer`: `#252A33`
  - `surfaceContainerHigh`: `#2D3440`
  - `surfaceContainerHighest`: `#384150`
  - `outlineVariant`: `#2FFFFFFF` (Subtle top-edge specular highlight on floating pills)
- **Semantic Accents**:
  - Folder Colors (6): Blue `#61A0FF`, Green `#80DC78`, Orange `#FF9200`, Purple `#E371FF`, Red `#FF6A61`, Yellow `#FFC52F`.
  - Sticky Note / Flashcard Pastels (Light / Dark pair): Yellow (`#FFF3B0`/`#4C451F`), Blue (`#D4F1FF`/`#214A50`), Green (`#E2F7B0`/`#3E491E`), Pink (`#FFD6E6`/`#673547`), Purple (`#E4E2FF`/`#3F3E78`), Orange (`#FFD4BC`/`#623B28`).

## 2. Typography & Iconography
- **Type Pairing**: Clean geometric sans-serif for UI controls, toolbars, and body; editorial serif display (`FontFamily.Serif` or bundled serif) for welcome headers, empty states, and section titles to give warmth and polish.
- **Tabular Numerals**: Always use `fontFeatureSettings = "tnum"` for page numbers (`1 / 12`), zoom percentages (`100%`), ruler degrees (`45.0°`), and stroke width readouts (`2.5 mm`) so numbers never jitter when changing live.
- **Single Icon System**: Use Material Symbols / Material Rounded icons consistently (`Icons.Rounded.*` + custom crisp 24dp vector drawables for pen/highlighter/lasso/ruler/tape/zoombox). Never mix sharp, outlined, and third-party mismatched icon styles in the same toolbar.

## 3. Floating Pill & Zero-Reflow Chrome Rules
- **Zero Canvas Reflow**: Never push or shrink the drawing canvas when opening a tool popover, color picker, selection bar, or export menu. All editor chrome floats cleanly over the canvas inside a `Box` overlay using `Popup` / `AnchoredPopover` with safe window insets.
- **Floating Pill Surface (`FloatingPillSurface`)**:
  - Corner radius `CircleShape` (pills) or `RoundedCornerShape(22.dp)` (popovers).
  - Subtle `0.75.dp` hairline border (`outlineVariant`), soft dual-layer ambient shadow (`elevation = 6.dp` light, subtle specular border dark), translucent surface (`alpha = 0.94f`, optional `RenderEffect` blur on API 31+ when budget permits).
- **1-Tap Quick Control**: Keep 4–5 favorite color dots and 3 stroke-width dots immediately tappable on the floating bar (`QuickControlPill`). Tapping an already-selected tool opens its anchored popover with a **Live Stroke Preview** canvas.

## 4. Motion & Responsiveness (120fps)
- **Interruptible Springs**: Prefer `spring(dampingRatio = 0.82f, stiffness = 480f)` for pill transitions, popovers, selection bars, and press scale (`0.96f`). Avoid rigid linear tweens.
- **Adaptive Layouts**: Always branch on `WindowSizeClass` (`Compact` < 600dp, `Medium` 600–840dp, `Expanded` >= 840dp):
  - `Compact` (Phone): Floating bottom pill navigation + swipe drawer for folders; compact collapsible editor pill.
  - `Medium` / `Expanded` (Tablet / Foldable): Collapsible persistent Master-Detail sidebar + multi-column note grid + full floating toolbox with quick controls + multi-note tab strip.
- **Edge-to-Edge**: Always enable `enableEdgeToEdge()`, respect `windowInsetsPadding(WindowInsets.safeDrawing)` on chrome while letting the canvas bleed seamlessly edge-to-edge underneath.
