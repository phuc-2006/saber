---
name: android-low-latency-ink-engine
description: Architecture and performance standards for Saber's 4ms Native Android Ink Engine using Jetpack Ink 1.0, Front-Buffered Rendering, Stylus MotionEvent pipeline, One-Euro stabilization, AGSL shaders, and zero-jank Compose interop. Use whenever editing engine:ink, core:pdf, or canvas rendering in saber-android/.
---
# Saber Native Android Low-Latency Ink Engine Standards

Follow these rules in `saber-android/engine/ink` and `saber-android/feature/editor` to maintain ~4ms wet-ink responsiveness and locked 60–120fps panning/zooming.

## 1. Strict 3-Layer Canvas Separation
Never redraw committed strokes on every stylus move event:
1. **Layer 1 — Static Paper & PDF Layer**: Vector paper patterns (`PaperBackgroundRenderer`) and async PDF tiles (`PdfTileCache`) drawn only when viewport transform, page template, or dark-mode inversion changes.
2. **Layer 2 — Dry (Committed) Ink Layer**: Uses `androidx.ink.rendering.android.canvas.CanvasStrokeRenderer` (plus cached offscreen bitmap/RenderNode tiles per page for large stroke counts). Repaints ONLY when a stroke commits, erases, moves, or changes color.
3. **Layer 3 — Wet (In-Progress) Ink & Interactive Overlay**:
   - Powered by **`androidx.ink:ink-authoring:1.0.0`** (`InProgressStrokesView` / front-buffered rendering) for ~4ms hardware front-buffer display of the active stroke.
   - Interactive overlays (Ruler, Study Tape, Lasso marquee, Hold-to-Draw ghost preview, Laser fade) render in lightweight draw-phase layers isolated from Compose recomposition.

## 2. Stylus Input Pipeline Rules
- **Unbuffered Dispatch**: Call `view.requestUnbufferedDispatch(event)` on `ACTION_DOWN` for stylus/drawing pointers so Android delivers raw 120–240Hz samples without vsync batching.
- **Motion Prediction**: Feed `ACTION_MOVE` events to `androidx.input.motionprediction.MotionEventPredictor` for wet-ink preview ONLY. Never persist predicted points into the final `Stroke` model — replace them when real events arrive.
- **Full Axis Capture**: Read `event.getToolType(index)` (`TOOL_TYPE_STYLUS`, `TOOL_TYPE_ERASER`, `TOOL_TYPE_FINGER`), normalized pressure (`event.pressure.coerceIn(0f, 1f)`), `AXIS_TILT`, `AXIS_ORIENTATION`, and stylus button state (`BUTTON_STYLUS_PRIMARY` / `BUTTON_STYLUS_SECONDARY`).
- **Palm Rejection Rollback**: Handle both `ACTION_CANCEL` and `MotionEvent.FLAG_CANCELED` (API 33+) by calling `cancelStroke(strokeId, event)` on `InProgressStrokesView` and discarding uncommitted state so accidental palm marks never stick.
- **One-Euro Filter Stabilization**: Apply velocity-adaptive One-Euro filtering (`minCutoff`, `beta`) configurable 0–100% so slow precision writing is silky smooth while fast strokes stay crisp with zero rubber-banding lag.

## 3. Geometry, Brushes & Shaders
- **Spatial Acceleration**: Every stored stroke maintains an immutable axis-aligned bounding box (`RectF`) plus `androidx.ink.geometry` meshes so Eraser hit-tests, Partial/Pixel Eraser splitting, Lasso selection, and viewport culling reject non-overlapping strokes in O(1) bounds checks.
- **Non-Overlapping Highlighter**: Composite highlighters in a dedicated alpha-capped layer (`BlendMode.Darken` on light paper, `BlendMode.Lighten` on dark inverted paper) so overlapping strokes never double-darken text.
- **Creative Brushes**: Implement Pencil grain and Watercolor blend using AGSL `RuntimeShader` (API 33+) with clean Paint/BitmapShader fallback on API 29–32.

## 4. Compose Recomposition Hygiene
- Never allocate `Paint`, `Path`, `Matrix`, or `Brush` inside `DrawScope` or `Composable` bodies — hoist and remember them or keep reusable objects on the renderer.
- Pass viewport transform matrices via `State` read only in `graphicsLayer { ... }` / `drawBehind { ... }` (deferred draw-phase reads) so pinch-zooming NEVER triggers Compose recomposition of toolbars or sibling UI!
- Run PDF rendering, `.sbn2` BSON parsing, thumbnail decoding, and Room queries strictly off the main thread (`Dispatchers.IO` / `Dispatchers.Default`).
