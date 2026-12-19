# Anatej Photo Editor design and engineering review

## Recommendation

Redesign the editing workspace in Compose. Keep the renderer, LUT parser, segmentation and project storage behind tested interfaces. The most confusing interactions come from how the screen presents tools and manages modes. Replacing the imaging engine would add risk without addressing those interactions.

This review follows the Kotlin source and the six [repository screenshots](screenshots/). The screenshots show wide layouts. Phone behavior below is inferred from constraints. Neither local emulator had the editor installed. No runtime or performance measurements were taken.

## Fix first

| Priority | Finding and source | Change and validation |
| --- | --- | --- |
| P0 | EditorViewModel.kt 1706–1747 decodes each batch photo but passes the original edit's subject mask and surface normals into every render. Background dimming or lighting can land on the wrong person. | Separate portable edits from image analysis. Recompute required masks and normals per input. Make crop and local lighting opt-in. Test portraits with subjects on opposite sides and a landscape with no person. Report skipped effects and allow retry of failed files. |
| P0 | EditorScreen.kt 344–355 clamps the preview to a minimum of 140 dp even when the available maximum is smaller. Kotlin throws for an inverted range. The 300 dp bottom panel at line 643 makes short windows particularly vulnerable. | Fit the image inside the actual bounds, handling zero space. Collapse the panel before sacrificing the preview. Test with a loaded photo at 139, 140 and 141 dp of available height, in split screen and after rotation. |
| P1 | EditorViewModel.kt 1321–1361 renders an earlier snapshot and clears the current unsaved flag on success. Undo and editing remain available during export. | Record document ID and edit revision at export. Mark only that revision exported. Start export, change exposure, then verify the newer edit remains pending. Also test switching photos. |
| P1 | EditorScreen.kt 155–167 clears each message or error inside a LaunchedEffect keyed by that same value. Recomposition can cancel the snackbar before it is read. | Consume one event stream from a stable collector. Keep failed exports visible with Retry. Test two quick undo actions followed by an export failure. |
| P1 | EditorScreen.kt 425–430 labels a control “Drag light” while tapping it turns lighting off. The drag versus pan choice is farther down the panel at 895–896. | Put a visible Move light / Pan switch by the canvas and a separate on/off switch in Relight. Make instructions noninteractive. Hide the mask overlay on tool exit. Verify switching to Crop leaves the lighting effect applied with no guides. |

## Proposed workspace

On a phone, keep the tool bar anchored at the bottom, with controls above it. The current rail sits between the image and the panel. Keep the same navigation position when moving from a simple slider to curves or crop.

~~~
  Back     Draft saved       Undo   Redo   Export

                 Photo at fit
            (tap to hide controls)

  Fit                       Hold for original
  ───────────────────────────────────────────
  Tone  ▾                         Reset tone
  Exposure   Contrast   Highlights   Shadows
  − ───────────────●───────────── +   +0.4 EV
  ───────────────────────────────────────────
  Looks      Adjust     Relight     Frame
~~~

Use a compact panel for one parameter and an expandable panel for grids, curves and the mixer. Preserve the active parameter, scroll position and zoom when changing tools within a photo. Reset temporary modes when opening another photo. On wide screens, put the same tools at the top of a resizable side panel. At the current 700 dp breakpoint the fixed 430 dp panel leaves only 270 dp before preview padding. Choose the layout from the space needed by both panes.

| Area | Interaction |
| --- | --- |
| Home | Lead with Open photo and a real thumbnail for Resume draft. Keep Library visible. Move the decorative hero and feature instructions out of the repeat-use path. Show tips when a tool is first opened. |
| Looks | Start with Original, Favorites and recent looks. Preview on the user's photo. Selecting a look reveals strength immediately. Present imported LUTs and saved recipes here, with a clear indication of which effects stack or replace one another. |
| Adjust | Offer Auto as an undoable action with a summary of changes. Replace the 19 sliders preceding curves and HSL in EditorScreen.kt 1031–1099 with a labeled group picker for Tone, Color, Curves, Mixer, Finish and Retouch. Show changed values in each group. Provide one-tap reset per parameter and explicit group reset. |
| Relight | Start with an on-image handle and intensity. Reveal softness, color and depth options on expansion. Show whether subject detection is ready, unavailable or still processing. Keep pinch zoom consistent. |
| Frame | Combine Crop and Square. Distinguish “Crop to square” from “Fit whole photo” with adjacent thumbnails. Show background options only for fit. Offer straighten, rotate and flip alongside aspect ratio. |
| Compare | Hold for the original, release to return. Offer Split explicitly with a visible close action. Keep framing aligned when comparing color edits. Provide a tap alternative to holding. |
| Export | Replace Save with Export. Show output dimensions, format, watermark and destination with a primary Save copy action. Offer Share from the result. Back should flush the current draft and return home. Reserve Discard for an explicit action with confirmation. |

## Visual direction

Keep the warm amber accent and charcoal background from Design.kt. Use a neutral gray surround for judging color. Reserve amber for selection, active slider position and the primary action. The current wide screenshots give metadata, mode chips and controls very similar visual weight. Remove persistent dimensions and processing statistics from the canvas and put them in Info. Use one flat tool surface, sentence case, 12–14 sp tool labels instead of 8.5 sp, and aligned numeric values. Replace text glyphs with consistent icons. Give actions 48 dp hit areas and expose selected state, slider values and reset actions to TalkBack. Test large type and long translated labels.

## Implementation order

1. Cover batch inputs, preview bounds, export revisions and feedback with regression tests. The checked-in unit tests cover models and LUT parsing. Add Compose tests for the editor flows.
2. Prototype Adjust and Relight first. Ask users to reduce highlights, move a light, zoom, compare, and return to highlights. Track wrong taps, unintended changes and whether they find each action without prompting. Compare with the current build on the same photos.
3. Split EditorScreen by tool. Keep persistent edits, temporary canvas modes and export progress separate. Extract a shared render and output pipeline from EditorViewModel for export, share and batch. Move crop, padding and watermark work off the main thread and test output consistency across paths.
4. Add multiple thumbnail drafts, named before/after versions and selective copy/paste of edits. Reuse the same group selector for batch export so users can see exactly which settings transfer. Defer new filters until the core editing tasks are easy to complete.
