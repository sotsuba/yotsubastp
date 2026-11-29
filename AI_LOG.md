# AI Agent usage log
Required by exam. Record actual sessions, not invented history.
## Entry template
- Date / agent / model if known:
- Task assigned and prompt summary:
- Files/code generated or modified:
- Errors or limitations observed:
- Verification performed (actual commands and results):
- Human review/corrections (leave pending until done):
- Related commit (if exists):

## Initial planning entry
- Agent: ChatGPT; task: summarize exam, propose architecture/roadmap, generate Markdown planning kit.
- Output: documentation only; no app/backend implementation or tests.
- Limitation: stack and production assumptions remain proposals; human review pending.

## 2026-11-25 — docs review
- Agent: Claude Code (claude-opus-5-5). Task: review Markdown kit for agent efficiency and consistency.
- Modified: AGENTS.md, PROJECT_CONTEXT.md, README.md, docs/PROGRESS.md, ROADMAP.md, REQUIREMENTS.md, ARCHITECTURE.md, ADR.md, phases/00–09.md.
- Changes: removed duplicated status/handoff boilerplate, scoped context loading per phase, recorded that repo has no code and no Git yet.
- Verification: documentation only; no build or tests exist.
- Human review: pending.
- Follow-up same day: AGENTS.md renamed to CLAUDE.md (user request); stack decision recorded (ADR 001 accepted).
- Follow-up: phases 00–02 split into atomic tasks (T#.#.#); commits decoupled from milestones per user.
- Follow-up: phase 01 layout/LOD decisions (map-app interaction model, 700×1000 portrait bowl, color channels, double-tap zoom, nearest-center hit).
- Follow-up: architecture revised for SWE/DevOps/data/MLOps practice; roadmap 03–12; ADR 010–016; EVENTS/TESTING updated.
- Follow-up: platform architecture regrouped into namespaces with allow-listed flows (ADR 017–018).
- Follow-up: docs/OPEN_PROBLEMS.md created (12 deferred problems); CLAUDE.md told not to load it by default.
- Follow-up: control plane added (ADR 019): admin module, config propagation, audit, static stability; DOMAIN/API/EVENTS/TESTING/phases updated.
- Follow-up: exam PDF re-read for restrictions (only Canvas/allocation/AI/submission rules); Google Play store readiness added as R15 + ADR 020; phases 00 (M0.4) and 02 (decisions, M2.10), TESTING, SUBMISSION, PROGRESS updated. Play requirements checked by web search (targetSdk 36 from 2026-08-31; 12 testers × 14 days for new personal accounts).

## 2026-11-25 — venue-agnostic map plan
- Agent: Claude Code (claude-opus-5-5). Task: prepare map design for multiple stadium layouts (user request).
- Modified: docs/phases/01.md (decisions, M1.1 rewritten around `Zone` data + `GridStand` + `LayoutValidator` + `TinyLayout` fixture; render/viewport/hit/VM tasks made layout-agnostic), docs/phases/02.md (zone chips from data, `ZoneId` filter, `PriceTable`), docs/ADR.md (021), docs/ARCHITECTURE.md, PROJECT_CONTEXT.md, docs/PROGRESS.md.
- Verification: documentation only; no map code existed yet, nothing built or tested.
- Human review: pending.

## 2026-11-25 — monorepo layout
- Agent: Claude Code (claude-opus-5-5). Task: reorganize repo so Android is not the root (user request).
- Changes: Android project → `android/`; `.gitignore` split and signing rules restored; ADR 022 (supersedes 008); README, CLAUDE.md, PROJECT_CONTEXT, ARCHITECTURE, SUBMISSION, PROGRESS, phases 00/02 updated.
- Verification: `cd android && ./gradlew assembleDebug` → BUILD SUCCESSFUL. Device launch not tested.
- Human review: pending (reopen `android/` in Android Studio).

## 2026-11-25 — SDK levels + uncommit
- Agent: Claude Code (claude-opus-5-5). User request: undo unpushed scaffold commit (keep staged), fix root .gitignore, delete root .idea/.gradle, change SDK.
- Changes: `git reset --soft HEAD~1`; minSdk 24 / targetSdk 36; adaptive icons → mipmap-anydpi-v26; root .gitignore += /.idea/, /.gradle/.
- Verification: `./gradlew assembleDebug testDebugUnitTest` → BUILD SUCCESSFUL. Device launch not tested.

## 2026-11-25 — M0.3 (T0.3.2–T0.3.6)
- Agent: Claude Code (claude-sonnet-5-5). Task: complete M0.3 up to the human launch check (user request).
- Changes: lifecycle-viewmodel-ktx/runtime-ktx 2.9.4 in version catalog + `app/build.gradle.kts` (Material already present); empty packages `geometry`, `viewport`, `state`, `ui.sheet` (`.gitkeep`) and `ui.map`; `ui/map/StadiumMapView.kt` (draws `map_background` colour only); `activity_main.xml` now CoordinatorLayout (`@+id/main`) with full-screen `StadiumMapView`; `ExampleUnitTest` → `PlaceholderTest`.
- Verification: `./gradlew assembleDebug testDebugUnitTest` → BUILD SUCCESSFUL, 1 test, 0 failures. Needed `./gradlew --stop` and `JAVA_HOME` = Gradle's JDK 25 because a daemon using the VS Code Java extension's JRE (no `jlink`) broke the build. Device launch not tested.
- Human review: pending (T0.3.7).

## 2026-11-25 — M0.4 (T0.4.1–T0.4.3)
- Agent: Claude Code (claude-sonnet-5-5). Task: release config (user request).
- Changes: `android/app/build.gradle.kts` optional `signingConfigs.release` from git-ignored `android/keystore.properties` (keys: storeFile, storePassword, keyAlias, keyPassword). T0.4.1/T0.4.2 needed no code change (edge-to-edge + insets and R8 `optimization.enable` already in scaffold).
- Verification: `./gradlew assembleRelease` → BUILD SUCCESSFUL (before and after the change, unsigned); `./gradlew assembleDebug assembleRelease` without keystore.properties → BUILD SUCCESSFUL. Signed path untested (no keystore yet). Device not tested.
- Human review: pending (T0.3.7, T0.4.4).

## 2026-11-25 — Phase 01 (T1.1.1, T1.4.1, T1.4.3)
- Agent: Claude Code (claude-sonnet-5-5). Task: smallest demo-able slice, one task at a time (user request). An earlier attempt wrote all of M1.1 in one go; user asked to revert it, and the files were deleted before commit.
- Changes: `geometry/WorldGeometry.kt` (WorldPoint, WorldRect); `viewport/Viewport.kt` (ScreenPoint, Viewport, `Viewport.fit`).
- Verification: `./gradlew compileDebugKotlin` → BUILD SUCCESSFUL after each task. No unit tests yet; device shows the unchanged grey Phase 00 screen.
- Human review: user approved ticking T1.1.1, T1.4.1, T1.4.3; user doubts `fit` works until it is drawn or tested.
- Follow-up (same day): user asked to reorganize Phase 01 so each milestone ends in a phone demo. `docs/phases/01.md` rewritten into M1.1–M1.5 with renumbered task IDs; Decisions unchanged except one added line on milestone order. Old IDs in the entry above map to T1.1.1, T1.1.2, T1.1.4. No code changed.

## 2026-11-25 — Phase 01, M1.1 (T1.1.3, T1.1.5–T1.1.9)
- Agent: Claude Code (claude-sonnet-5-5). Task: finish M1.1, the fit-frame demo (user request).
- Changes: `viewport/ViewportTest.kt` (5 tests: round trip, formula, fit portrait/landscape/padding+offset origin); `StadiumMapView` fits the viewport in `onSizeChanged`, applies it via `canvas.save/translate/scale/restore`, draws a placeholder 700×1000 frame and sample squares.
- Verification: `./gradlew assembleDebug testDebugUnitTest` → BUILD SUCCESSFUL; ViewportTest 5/5, PlaceholderTest 1/1. Device launch done by the user; they reported it acceptable ("oke cung dc do"). Rotation refit not separately confirmed by the agent.
- Human review: T1.1.9 accepted by the user.

## 2026-11-25 — Phase 00, M0.5 CI (T0.5.1)
- Agent: Claude Code (claude-opus-5-5). Task: add Android CI that runs only on `android/` changes (user request); release build excluded (user: release is preparation only).
- Changes: `.github/workflows/android.yml` (push to main / PRs / manual; paths `android/**` + workflow file; JDK 21 Temurin; setup-gradle cache + wrapper validation; `assembleDebug testDebugUnitTest lintDebug`; reports uploaded on failure). ADR 023; phase 00 M0.5; phase 03 M3.3 narrowed; PROGRESS.
- Verification: locally `cd android && ./gradlew assembleDebug testDebugUnitTest lintDebug` → BUILD SUCCESSFUL (JDK 21). Workflow not yet run on GitHub.
- Human review: pending (T0.5.2).
- Follow-up (same day): user asked to check action versions. `gh api .../releases/latest` → checkout v7.0.1, setup-java v6.3.0, gradle/actions v6.4.1, upload-artifact v7.0.2; all four pins were outdated (v5/v5/v4/v4). Bumped to v7/v6/v7; replaced `setup-gradle` (v6 caching is proprietary, separate terms) with `setup-java` `cache: gradle` + `gradle/actions/wrapper-validation@v6`. YAML parses; not yet run on GitHub. CLAUDE.md: proposed commit messages now include a branch name (user request).

## 2026-11-25 — Phase 01, M1.2 (T1.2.1–T1.2.13)
- Agent: Claude Code (claude-sonnet-5-5). Task: finish M1.2 static map (user request); user first asked for the data-class tasks, then the layout tasks that use them, then to finish the milestone and trim it to what the demo needs. This deviates from one-task-at-a-time at the user's explicit request.
- Changes: see PROGRESS handoff. M1.2 trimmed from 19 to 14 tasks and renumbered (no other file referenced the old IDs except the previous handoff).
- Verification: `cd android && ./gradlew assembleDebug testDebugUnitTest lintDebug` → BUILD SUCCESSFUL, 17 tests 0 failures. First test run had 1 failure from a wrong expected value written by the agent in GridStandTest (3-row stand bottom = 130, not 110); test fixed, production code unchanged. Rendering not seen on a device by the agent.
- Human review: user approved ticking done tasks; T1.2.14 pending.

## 2026-11-25 — Phase 01, M1.4 (T1.4.1–T1.4.11)
- Agent: Claude Code (claude-sonnet-5-5). Task: implement the whole M1.4 plan in order without per-task review stops (user request; deviates from one-task-at-a-time at their explicit instruction).
- Changes: `Viewport` (panBy, zoomAround with optional target focus, clamp); ViewportTest +7 tests (focal point, min/max, pinch pan, clamp, TinyLayout); `StadiumMapView` gestures, animated double-tap, seat label level of detail. Design choice: clamp centers a map smaller than the view and otherwise keeps the view fully covered (stricter than "never fully leaves").
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug` -> BUILD SUCCESSFUL, 28 tests 0 failures. One test failed first because the agent compared floats with exact equality; test fixed, production code unchanged. Gestures not run on a device by the agent.
- Human review: T1.4.12 pending.

## 2026-11-25 — Phase 01, M1.5 trimmed + implemented (T1.5.1–T1.5.7)
- Agent: Claude Code (claude-sonnet-5-5). User asked for the smallest M1.5 demo; plan cut from 17 to 8 tasks (repository/PriceTable deferred, tests merged), then implemented in order.
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug` -> BUILD SUCCESSFUL, 38 tests 0 failures. Not run on a device.
- Human review: T1.5.8 pending.

## 2026-11-25 — Source reorganization (user request, no behavior change)
- Agent: Claude Code (claude-sonnet-5-5). Packages now: `model/` (data classes, SeatStatus), `layout/` (GridStand, LayoutValidator, HitTester), `viewport/`, `selection/` (SeatSelection rules + Rejection, extracted from the ViewModel), `data/mock/` (MockInventory, DefaultStadium), `fixtures/` (test TinyLayout). StadiumMapView split deferred until device checks T1.4.12/T1.5.8.
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug` -> BUILD SUCCESSFUL, 41 tests 0 failures (2 new in SeatSelectionTest). Script run touched `ExampleInstrumentedTest.kt` by mistake; reverted with `git checkout`. Nothing committed or pushed (user does that).

## 2026-11-25 — Phase 00/01 closed
- User reported device checks done and asked to treat phases 00 and 01 as finished. Phase 01 had no open tasks. T0.4.4 and T0.5.2 left unticked on purpose (no confirmation of keystore/CI run); PROGRESS notes this.
- Correction (same day): user said T0.4.4 (keystore) and T0.5.2 (CI green) were actually done and only the ticks were forgotten. Both ticked on the user's word; the agent did not verify them. PROGRESS updated.

## 2026-11-25 — StadiumMapView split (user request, no behavior change)
- Agent: Claude Code (claude-sonnet-5-5). `ui/map/`: `MapRenderer` (208 lines), `MapGestureController` (111), `StadiumMapView` (109, was 336).
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug` -> BUILD SUCCESSFUL (first build failed: `context` was not a property in MapRenderer; fixed). Gestures not re-run on a device after the split. Lint: ClickableViewAccessibility and 2 UseKtx warnings remain.

## 2026-11-25 — Prior-art survey (user request, docs only)
- Agent: Claude Code (claude-opus-5-5). Web survey of high-demand ticketing systems (SeatGeek, Cloudflare, AWS waiting rooms; Shopify, Alibaba, pretix inventory locking; seats.io holds; Ticketmaster, Ticketbox incidents; 12306). Reading list and considerations saved to docs/TODO_HUMAN.md for later review; no ADR or roadmap change.
- Verification: none needed (no code). Figures come from vendor/company posts and were not independently verified.

## 2026-11-25 — Phase 02, M2.1 Legend (T2.1.1–T2.1.2)
- Agent: Claude Code (claude-sonnet-5-5). User asked to work per milestone instead of per task. Legend = `layout/view_legend.xml` (4 `TextView` items, `drawableStart` vector swatches `drawable/legend_{available,selected,booked,locked}.xml` using the `map_*` colors; `contentDescription` per item), included top-start in `activity_main.xml`. Swatch shapes mirror `MapRenderer`: available = outline, selected = green fill + outline, booked = gray fill, locked = outline + amber cross.
- Verification: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./gradlew assembleDebug testDebugUnitTest lintDebug` -> BUILD SUCCESSFUL, 41 tests 0 failures. First attempt failed: Gradle daemon was using the VS Code JRE (no `jlink`); `./gradlew --stop` + JDK 21 fixed it. Not run on a device.
- Human review: T2.1.3 pending (legend vs map center, portrait/landscape).

## 2026-11-25 — Phase 02, M2.2 Filter state (T2.2.1–T2.2.6)
- Agent: Claude Code (claude-sonnet-5-5). `selection/FilterState` (zone + case-insensitive trimmed label query, `isEmpty`), `UiState.filter` + `matchCount`, ViewModel `setZone/setQuery/clearFilter` persisted in `SavedStateHandle` (unknown saved zone dropped on restore). Tests: `FilterStateTest` (6), 3 new in `StadiumViewModelTest` (selection untouched by filter, matchCount/clear, restore).
- Found: commit #8 (legend) contained only the drawables and `view_legend.xml`; the `colors/strings/themes` entries and the `<include>` in `activity_main.xml` were not committed, so HEAD did not build (`resource ... not found`). Re-applied those M2.1 edits unchanged (uncommitted) to verify.
- Verification: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./gradlew assembleDebug testDebugUnitTest lintDebug` -> BUILD SUCCESSFUL, 50 tests 0 failures. Not run on a device (no UI change in M2.2).
- Human review: none required for M2.2.

## 2026-11-25 — Phase 02, M2.4 Animated reset (T2.4.1–T2.4.3)
- Agent: Claude Code (claude-sonnet-5-5). `Viewport.lerp(target, t)` (pure Kotlin) + `lerpEndpointsAndMidpoint` test; reset ImageButton (bottom-end, 48dp, contentDescription) calls `StadiumMapView.resetViewport()`, which animates to the fitted viewport via `MapGestureController.animateTo` (300 ms, decelerate). Reuses the zoom animator, so `ACTION_DOWN`/pinch-begin/`fit()` cancel it (T2.4.3). Selection and filter untouched.
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug` -> BUILD SUCCESSFUL, 52 tests 0 failures. Not run on a device.
- Human review: check on device that reset animates and a touch mid-animation stops it.

## 2026-11-25 — Phase 02, M2.5 Bottom sheet (T2.5.1–T2.5.6)
- Agent: Claude Code (claude-sonnet-5-5). `model/PriceTable`, `UiState.selectedSeats` (layout order) + `totalVnd`, `SelectedSeatAdapter`, sheet layout (`BottomSheetBehavior`, peek 72dp, max height 60% via `maxHeight`), remove button -> `toggle`. Tests: ordering/pricing/total, no duplicates after toggle/filter/clear sequences.
- Mistake caught: my first no-duplicates test had a wrong expected value (miscounted toggles); fixed the test, not the code.
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug` -> BUILD SUCCESSFUL, 54 tests 0 failures. Not run on a device.
- Human review: check on device that the sheet peeks/expands, caps at 60%, rows remove seats, reset button follows the sheet.
- M2.5 follow-up: user reported the sheet was not visible. Cause (found by adb screenshot + a temporary log): root padding for system bars offsets CoordinatorLayout children, pushing the sheet 72px down and clipping it; also sheet colour equaled the map background. Fix: insets on the top overlay and the sheet, distinct sheet colour, reset button moved to the legend row (anchoring it to the sheet put it behind the sheet). A duplicate `resetView` id I left in the layout was caught by lint. Temporary debug log removed.
- Landscape fix (user report: UI very weird in landscape): portrait overlay (chips + search + legend ~340px) plus restored expanded sheet left almost no map. Added `layout-land` with a side panel and `controls_overlay_map` bool; insets and map top inset depend on it. Build/tests/lint pass. Not verified on device in landscape: adb could not rotate the phone (WRITE_SETTINGS denied, `cmd window user-rotation` had no effect). Human check needed.
- Landscape follow-up (adb screenshot from user's phone): collapsed sheet hid the map bottom; panel used theme black. Added `bottom` to `Viewport.fit/clamp` (+ test), `StadiumMapView.bottomInsetPx` = sheet peek; panel uses `sheet_background`. That change exposed a portrait overlap (map centered up under the legend), fixed by using the whole top overlay (incl. legend row) as the portrait top inset. Portrait verified by screenshot; 55 tests, 0 failures, lint OK.

## 2026-11-25 — Phase 02, M2.7 Rotation and landscape
- Agent: Claude Code (claude-sonnet-5-5). Found main lacked M2.5 and the landscape layout (they live on `feat/selection-sheet`), so branched `feat/rotation-landscape` from it. No code change needed for T2.7.2: `onSizeChanged` calls `fit()` and rotation recreates the activity; state persists via ViewModel/SavedStateHandle.
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug` -> BUILD SUCCESSFUL. adb could not rotate the phone (WRITE_SETTINGS denied), so landscape was not observed.
- Human review: T2.7.1 (landscape fits) and T2.7.3 (rotate with selection + filter) still need a manual check.
- Rotation crash (user report: app exits to home on rotating to landscape). logcat: `IllegalArgumentException: Wrong state class ... CoordinatorLayout$SavedState ... id/main`. Cause: `id/main` was a CoordinatorLayout in portrait but a LinearLayout in `layout-land`, so restored view state mismatched. Fix: landscape root is now a CoordinatorLayout (`main`) wrapping the LinearLayout (`landContent`). Build/lint/tests OK, reinstalled; rotation not re-verified by me (adb cannot rotate). Lesson: same id must be the same view class across layout qualifiers.
- Second rotation crash (same cause class): `ClassCastException AbsSavedState cannot be cast to ScrollView$SavedState`; `topOverlay` was a LinearLayout in portrait but a ScrollView in landscape. Landscape `topOverlay` is now a LinearLayout wrapping an id-less ScrollView. Compared all ids across both layouts by script: no other class mismatch. Reinstalled; rotation still not verified by me.

## 2026-11-25 — Phase 02, M2.6 Locate (T2.6.1–T2.6.3)
- Agent: Claude Code (claude-sonnet-5-5). `ScreenRect`, `Viewport.centerOn(world, visible, newScale)` + 2 tests; locate button per sheet row (`ic_locate`, contentDescription per seat); `StadiumMapView.locate` (zoom to >=48dp seat, center in visible area, clamp, animate); `MapRenderer.setHighlight` ring (`drawCircle`, reused paint, no allocation), alpha animated 1->0 over 1.5 s by the view. Highlight cleared on layout change/detach. Sheet collapses on locate so the visible area equals the fit area.
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug installDebug` -> BUILD SUCCESSFUL, 57 tests 0 failures. Not exercised on a device by me.
- Human review: tap locate on a row (seat centers above the sheet, ring fades ~1.5 s), including an edge seat and with the sheet expanded; touching the map mid-animation stops the pan.

## 2026-11-25 — Design prototype (outside phases)
- Agent: Claude Code (claude-opus-5-5). User asked for a clickable Material 3 booking prototype in one HTML file (phone frame 412×915, portrait + landscape) with mock `data.json`, then a richer ticket screen and a seeded ticket.
- Files: `design/prototype/prototype.html`, `design/prototype/data.json`, `design/prototype/gen_data.py` (deterministic generator).
- Tried and reverted: an exam-layout mode mirroring `android/` (200 seats, bottom sheet, 4 states), nearest-seat hit test, a map/list split handle and a resale glyph. User: keep the original prototype UI, do not treat `android/` as its source of truth. Kept only internal refactors with no visible change (multi-section geometry helpers, shared viewport code, checkout/booking over a seat list).
- Verification: `node --check` on the inline script; jsdom smoke test (scratchpad, not committed; sizes stubbed, no layout) of the listing flow: 13/13 checks pass, no runtime errors. Not opened in a real browser or on a device (no headless browser available).
- Human review: pending (visual check in a browser, portrait + landscape).
- Follow-up (same day): user asked to design for high concurrency and fairness, with one ticket per person. Changes: purchase limit 1 per account (quantity filter and quantity screen removed, "Bạn đã có vé" state), virtual waiting room for `hot` events (random draw at sale open, device check, position/ETA, rules card), seat hold as a simulated request that can lose the race (conflict → nearest free seat preselected), live seat takeover by other buyers on hot events, hold 5 min without extension and released on back/expiry, named tickets and face-value resale, a "Nhật ký công bằng" panel (event log, metrics, JSON export). Data: `hot`, `queueSize`, `purchaseLimit`, `holdMinutes: 5`, resale priced at face value.
- Verification: `node --check`; jsdom smoke test 25/25 (waiting room, live takeover, hold, release on back, expiry, limit, log) plus a forced-conflict test 4/4; no runtime errors. Not seen in a real browser.
- Follow-up: ticket screen redesigned as a dark "pass" (full-bleed poster, pointer-driven tilt + foil, large gate/section/row/seat, boarding-pass stub, 3D flip to a back face with the route map), and a real QR zoom (FLIP from the small QR, sized from the phone screen with container units). Bug found by screenshot: `padding:5%` resolved against the overlay width, shrinking the landscape QR. First session with real screenshots: headless Chromium downloaded into the scratchpad (playwright-core), screens checked portrait + landscape; jsdom smoke 25/25.
- Follow-up: rolled the dark "pass" theme out to the waiting room (glowing gradient ring, phase stats, rules card), event detail (masked full-bleed poster, glass info card, dark CTA bar) and a "Vé sắp tới" mini-pass on home and on owned event detail; M3 dark-scheme tokens scoped to `.dark-scr`. Screenshots caught: `hidden` overridden by `.btn` display (pre-existing), `.ev-art svg` and `.q-ring svg` selectors hitting icons, a hard seam under the hero. Seat map and checkout not themed yet (pending user review). jsdom smoke 25/25.
- Follow-up: user flagged mixed light/dark screens. Whole app is now dark: M3 dark-scheme tokens moved to the device (`.device.dark-scr`), hard-coded light colours converted (seat map background/sections/stage/unavailable seats, VIP tag, verified-account card, disabled button, venue minis, route map), glow background on home and checkout, "Vé của tôi" uses the same mini pass as home. Added `#checkout/<ev>` deep link for review. Screenshots of every screen in both orientations; jsdom smoke 25/25.
- Follow-up: reviewed what of the prototype can move to `android/` (Kotlin/View, no Compose, minSdk 24, no network in phases 00–02). Added M2.11 to `docs/phases/02.md` (dark theme, dark map palette, seat state shape cues, legend restyle + status toggles, dark sheet/filter bar) before M2.8, recorded decisions (exam keeps 200 seats and multi-select; fairness rules, waiting room, checkout, QR are portfolio; no backdrop blur) and reworded T2.10.4. Docs only; no Android code changed.

## 2026-11-25 — Phase 02, M2.11 Visual alignment with the design prototype (T2.11.1–T2.11.8)
- Agent: Claude Code (claude-opus-5-5). User asked for the whole milestone in one pass (no per-task review).
- Branch `feat/dark-theme` from `origin/feat/locate-seat`: the M2.6 code (ticked in the phase file) is only on that branch, and M2.11 rewrites the same renderer.
- Theme/colors: dark-only M3 roles from the prototype `.dark-scr` tokens; chips use a Filter style with a translucent unchecked background; light system-bar icons forced.
- Map: `MapRenderer` rewritten. Kinds per seat in an `IntArray`; selected outlines, locked dashed outlines, dim overlay and two mark sets (centered / compact) are `Path`s rebuilt in `bindState`; the dash effect is created once per layout (dash lengths in world units). `draw` sets only stroke widths/colors and draws; loops are index-based over arrays (the old `forEachIndexed` over `List` allocated an iterator per frame).
- Design choices: available seats one color (zone shown by area tint) so the legend has exactly 4 states; legend floats and is not part of the portrait top inset, so collapsing it does not re-fit (and reset) the viewport; seat labels at label zoom move to the top of marked seats so they do not collide with the mark.
- Mistakes caught: lint NewApi (`paddingHorizontal` inside a style needs API 26); first chevron mapping was inverted; leftover no-op lines in `LegendBinder.setExpanded` removed before building.
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug` -> BUILD SUCCESSFUL, 61 tests 0 failures (+4: hidden status in `FilterState`, ViewModel hide/selection/clear, recreation). Contrast by script. No device attached: nothing seen on screen.
- Human review: screenshots portrait + landscape (theme, map zoomed in for marks, legend collapse/toggle, Clear restores hidden statuses), rotate with selection + filter + hidden status; review `MapRenderer` and `LegendBinder`.

## 2026-11-25 — Phase 02 plan: follow the design prototype
- Agent: Claude Code (claude-opus-5-5). User asked to update docs/phases/02.md so the Android app follows `design/prototype/`. Asked 4 scope questions; answers: full prototype in Phase 02, full Sky Arena, Vietnamese + English, ticket limit unsure ("check the exam PDF").
- Read the exam PDF (De_thi_giua_ky_CNTN2024.pdf, 5 pages). Findings: 50–250 objects on one Canvas (rubric 150–250); the main screen must be the Canvas map; the sheet may show one selected object or a list, with per-item removal "where it fits the topic"; extra features do not replace mandatory ones.
- Changes (docs only): 02.md decisions rewritten (direction, exam guardrails, seat count marked OPEN, per-event purchase limit, seat visuals by ticket type + status shape, navigation, language, data, hold); new milestones M2.12–M2.20; M2.8 moved after M2.13; README/video tasks extended. Conflicts recorded in PROGRESS.
- Not done: no code changed; the seat-count conflict needs the user's decision.
- Follow-up (same day): user decisions: Sky Arena cut to 250 seats (no ~1,540 version shipped); per-event ticket limit accepted; flow reworked so the Canvas seat map is the hub (events, detail, tickets, checkout branch from it and return to it); deadline first. 02.md updated: decisions (seat count, flow, priority), T2.12.5/T2.12.7, T2.14.3/3a, M2.15/M2.16 tasks, M2.9 moved before M2.14, new M2.21 submission refresh. PROGRESS open conflicts marked resolved. Docs only.

## 2026-11-25 — M2.11 device check and fixes
- Agent: Claude Code (claude-sonnet-5-5). User asked me to do the device checks myself through adb. Merge conflict help first: `origin/main` held the squashed locate commit (identical tree to the old branch base), so the resolution was "keep the branch version"; user merged #17.
- Installed `main` and drove the app with `adb shell input` + screenshots (read as images). Checks listed in PROGRESS. Rotation worked this time via `wm user-rotation lock 1`/`0`/`free` (earlier sessions could not rotate).
- Found by looking at the screens: expanded legend covered the map top-left; zone labels were drawn over the seats. Fixes on `fix/android-map-labels-legend`: zone labels moved under the seats with the prototype's gray (`#6E6D7A`); `legend_expanded_default` bool (false portrait, true landscape).
- Ticked T2.11.1/3/4/6/7/8 on the strength of those screenshots (user authorized the agent to run the human checks). Limits: one phone, no hardware-back test, no screen reader test.
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug installDebug` -> BUILD SUCCESSFUL, 61 tests.


## 2026-11-25 — M2.12 prototype data and venue geometry
- Agent: Claude Code (claude-sonnet-5-5). User asked to finish M2.12 without a review stop per task.
- State found: the code for T2.12.2–T2.12.9 and ADR 024/025 was already in the working tree (branch `feat/venue-data`), unticked and unverified. I reviewed it against the task checks, ran the build, and ticked the tasks. I did not rewrite it.
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug` -> BUILD SUCCESSFUL, 85 tests, 0 failures (needed a full JDK 21 as Gradle JVM; see PROGRESS). `cmp` shows assets/data.json equals design/prototype/data.json; Sky Arena has 249 seats (150–250).
- Not done: T2.12.1 stays open (ADR 024 awaits the user's OK). No device, so no install and no visual check. Human review fields not filled.
- Follow-up: user accepted ADR 024 and checked the app on their own device ("looks OK"); T2.12.1 ticked, ADR 024 set to Accepted.

## 2026-11-25 — M2.13 seat map parity with the prototype
- Agent: Claude Code (claude-sonnet-5-5). User asked for the whole milestone in one pass. Found the working tree on `main` (M2.12 was committed on `feat/venue-data`, unmerged), so I created `feat/map-parity` from it.
- Changes: pure Kotlin first with tests (`PriceRange`, `FilterState` types + price, `SeatSelection` limit, `SeatParts`, `SectionShapes`/`SectionHitTester`, layout gates), then ViewModel/UiState, then `MapRenderer` rewrite, `StadiumMapView` (section zoom, zoom buttons), legend, layouts (portrait + landscape), strings.
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug installDebug` -> BUILD SUCCESSFUL, 111 tests. Device checks by the agent listed in PROGRESS; screenshots were not saved to the repo. Found by looking: selection chip half hidden under the sheet and noisy slider ticks; both fixed.
- Not done: human checks of T2.13.1–6, 8, 9; no profiling. Human review fields not filled.
- Follow-up (same day): user checked the exam PDF question: chips/search are not required (§2.2 needs at least one filter criterion). Removed zone chips, search box and filter row; Clear moved next to the price label (INVISIBLE, not GONE, so the map does not re-fit). `./gradlew assembleDebug testDebugUnitTest lintDebug installDebug` -> BUILD SUCCESSFUL, 104 tests; portrait screenshot checked on the phone.

## 2026-11-25 — Phase 09 reduced to data analysis
- Agent: Claude Code (claude-sonnet-5-5). User rejected the supervised model for phase 09 and then the rule-based variant; they want DA-level insights on other topics.
- Changed: docs/phases/09.md rewritten (funnel, demand, friction insights), ROADMAP row 09, ADR 026 (Proposed), PROGRESS decision line.
- Not done: other docs may still describe the old phase 09 scope; listed in chat. No code or tests touched.

## 2026-11-26 — M2.8 performance review
- Agent: Claude Code (claude-sonnet-5-5). User asked for M2.8.
- T2.8.1: read `MapRenderer`, `StadiumMapView`, `MapGestureController`, `UiState`, `FilterState`. Found no allocation or string formatting in `onDraw`; findings and the accepted off-draw allocations are in PROGRESS "Performance (M2.8)". No code changed.
- Not done: T2.8.2 needs a device and a human (`adb devices` showed none). Human review fields not filled.

## 2026-11-26 — M2.14 app shell: navigation and language
- Agent: Claude Code (claude-sonnet-5-5). User asked for the whole milestone ("do M 2.14"), ahead of M2.9 in the plan's order; done on `feat/app-shell`.
- Changes: pure `nav/Route.kt` + `format/Formats.kt` with tests first, then `SeatMapFragment` (moved from MainActivity, behavior kept), activity host + navigator, top bar, placeholder screens, back handling for the sheet, `values-vi`, sheet row localization. New dependency fragment-ktx 1.9.1 (ADR 027, proposed).
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug installDebug` -> BUILD SUCCESSFUL, 119 tests. Device checks by the agent listed in PROGRESS; found and fixed a wrapping seat label in the sheet.
- Not done: Vietnamese on device, predictive back animation, human ticks for T2.14.1–4/3a. Human review fields not filled.

## 2026-11-26 — M2.15 Events and My tickets
- Agent: Claude Code (claude-sonnet-5-5). User asked for the whole milestone; same branch as M2.14 (`feat/app-shell`).
- Changes: pure search/filter, demo booking, gate lookup, dates and pick rule with tests first; then Events and My tickets screens, generated event art, mini pass, waiting-room placeholder, en + vi strings.
- Decisions taken without asking (listed in chat): demo booking seeded like the prototype so the pass is visible before checkout; "almost sold out" threshold scaled to 45% of the venue.
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug installDebug` -> BUILD SUCCESSFUL, 138 tests. Device checks by the agent listed in PROGRESS; two layout problems found by looking and fixed.
- Not done: human ticks for T2.15.1/3/3a/4, Vietnamese check. Human review fields not filled.

## 2026-11-26 — Portfolio plan review, ADR 028 (Kafka optional)
- Agent: Claude Code (claude-opus-5-5). User asked for a review of phases 03–12 for over-engineering, then whether Kafka is needed; a pasted second review corrected the reasoning (attempt load vs seat count, xid8 column for snapshot filtering, 3-arm experiment, consumer list vs real scope).
- Changed: ADR 028 (Proposed); ADR 006 and 015 superseded, ADR 019 CDC config propagation dropped; docs/phases/06.md rewritten; ROADMAP row 06.
- Not done: EVENTS.md, ARCHITECTURE.md (streaming namespace, diagram, control-plane principles), P07 and stale post-ADR-026 items still describe the old design. No code or tests touched.

## 2026-11-26 — Load tiers and per-event sale mode (ADR 029)
- Agent: Claude Code (claude-opus-5-5). User reviewed a flash-sale design diagram, agreed with Redis as reject-only pre-filter, and asked for tiered high-throughput scenarios.
- Changed: ADR 029 (Proposed); ARCHITECTURE "Load tiers" section and sale mode in the control-plane table; docs/phases/12.md M12.4 split into M12.4a–d.
- Not done: P07 still does not say the baseline must be taken in the P12 environment; P09 funnel still assumes queue data before P12 adds the waiting room. No code or tests touched.

## 2026-11-26 — ARCHITECTURE reorganized by stages (ADR 030)
- Agent: Claude Code (claude-opus-5-5). User pasted a staged ARCHITECTURE revision ("tools follow triggers") and asked to use it.
- Applied with fixes: telemetry experiment arms 1–2 in P07, arm 3 at S2 start (S1 has no broker); forecast removed from broker consumer count (it reads object storage); exam diagram matched to code (`CatalogRepository` + bundled JSON, 249 seats); static stability restated as testable while admin shares the deployable; S2 product scope marked as open decision. Backup of the previous file kept outside the repo.
- Also: ADR 030 added (Proposed), ADR 017 superseded; phases/12.md labelled 12a/12b; PROGRESS open decision for S2 scope.
- Not done: EVENTS.md topics, ROADMAP stages, P07/P08–P11 phase files against S2. No code or tests touched.

## 2026-11-26 — M2.22 map readability (plan + T2.22.1)
- Agent: Claude Code (claude-opus-5-5). User asked for big unsolved problems in the exam PDF, then for hidden ones; the agent read the map code and listed gaps. The user rejected the status filter ("why hide booked seats by hand?") and asked for a design centred on "bookable now", then ruled out color as the main signal (color-blind users).
- Agent produced PIL mock-ups with the app's colors (current / two-level / shape-based, color and grayscale); the grayscale showed the current map fails at default zoom. User chose the shape-based design.
- Changed: docs/phases/02.md M2.22 + Decisions; T2.22.1 code (FilterState, UiState.matchCount, StadiumViewModel, LegendBinder, SeatMapFragment, legend XML, strings en/vi, tests).
- Found while doing it: without the status filter `matchCount` never reached 0 (booked seats always matched), so the empty-state message would have disappeared; now counts only bookable seats.
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug` -> BUILD SUCCESSFUL, 118 tests, 0 failures. Not run on a device.
- Not done: human check of T2.22.1; branch is cut from main, which lacks M2.15. Human review fields not filled.

## 2026-11-26 — M2.22 T2.22.4 keep the view across a size change
- Agent: Claude Code (claude-sonnet-5-5). User asked for the next task.
- Changed: `viewport/Viewport.kt` (`visibleCenter`, `Viewport.restore`), `ViewportTest.kt` (5 tests). Docs: phases/02.md tick, PROGRESS handoff.
- Decision: the function takes the saved world center + zoom ratio (not the old viewport), so T2.22.5 can use the same call after rotation (saved state) and on a live inset change.
- First run: 1 failure, in the test, not the code (after a real rotation the saved center is already inside the map, so nothing was clamped); the clamp test now passes a corner center directly.
- Verification: `./gradlew testDebugUnitTest assembleDebug lintDebug` -> success, 142 tests, 0 failures. No device run (no UI change).
- Human review fields not filled.

## 2026-11-26 — M2.22 T2.22.5 keep the view on rotation (code)
- Agent: Claude Code (claude-sonnet-5-5). User said go on to the next task.
- Changed: `ui/map/StadiumMapView.kt` only (`fit()` replaced by `refit(keepView)`, `KeptView`, view saved state with a Bundle).
- Decisions: state lives in the View's own saved state, not the ViewModel (the viewport is view state; fragments are replaced with a back stack, so the view state is saved for back navigation too). The saved view applies only to the same layout id; if the size is still 0 it waits for the first real fit. Side effect: inset changes (e.g. filter bar height) no longer reset the zoom either.
- Verification: `./gradlew testDebugUnitTest assembleDebug lintDebug` -> success, 142 tests; installed; on user request the agent then checked it on the device via adb screenshots (rotate both ways while zoomed, Events → back, Reset, rotate at fit): all as expected.
- Human review fields not filled.

## 2026-11-26 — M2.22 T2.22.6 redraw only on change
- Agent: Claude Code (claude-sonnet-5-5). User said "next task".
- Changed: `ui/map/StadiumMapView.kt` (skip `invalidate()` when the clamped viewport is unchanged), `viewport/Viewport.kt` (`zoomAround` returns `this` at a scale limit without pan), `ViewportTest.kt` (2 tests).
- Verification: `./gradlew testDebugUnitTest assembleDebug lintDebug` -> success, 144 tests. Device: gfxinfo frame counts listed in PROGRESS (blocked drags 0 frames, moving drag 42); the zoom-button case is masked by the button ripple and was not proven.
- Human review fields not filled.

## 2026-11-26 — M2.9 README and clean build
- Agent: Claude Code (claude-sonnet-5-5). User asked for M2.9, short and concise.
- Changed: README.md (rewritten); phases/02.md ticks T2.9.1–T2.9.5; PROGRESS handoff.
- Facts in README checked against code/data: 249 seats in 19 sections (data.json), 12 dp tap tolerance, inventory rule from `InventoryBuilder`, saved keys in `StadiumViewModel`.
- Verification: `./gradlew clean assembleDebug testDebugUnitTest` -> success, 144 tests, 0 failures.
- Not done: video link (human), AI_LOG not linked from README because docs/ is untracked. Human review fields not filled.

## 2026-11-26 — Target system diagram and portfolio phase updates
- Agent: Claude Code (claude-opus-5-5). User asked how Argo CD and Kafka could make sense, then for missing DevOps tools, a diagram of the new system, observability and C-level insight, grouping by k8s namespace, and a check against real systems used only to decide the diagram.
- Produced: a private artifact page (runtime diagram by stage, namespace map, delivery lanes, ops, insight KPIs, not-doing list). Real-system sources found by web search (SeatGeek, Cloudflare, Stripe, Shopify, Mercari, Fever, Google SRE Workbook, Airbnb Minerva); only search snippets were read, not full articles.
- Decisions taken into the diagram: waiting-room gate at the edge with block/throttle modes; idempotency keys with TTL; replication slot lag alert with Debezium; burst-on-baseline load shape; one namespace per deployable; preview env with own DB + TTL.
- Changed: docs/ADR.md (031 toolchain by stage + not-doing list, 032 namespaces per deployable, 033 insight/reporting), docs/phases/03, 04, 06, 07, 08, 09, 10, 11, 12, docs/PROGRESS.md.
- Follow-up (user: sync docs with the diagram): ARCHITECTURE.md rewritten around stages + ADR 031–033 (S1/S2 mermaid with edge, PITR, Evidence; S3 namespace table; toolchain, observability, insight sections; allowed flows per consumer); EVENTS.md (`source` required, topics S2-only, removed risk/config topics, schema registry, slot lag); TESTING.md Data/Load/Ops rows; P04 M4.4 wording. Mermaid not rendered to check. No code or tests touched.
- Human review fields not filled.

## 2026-11-27 — ARCHITECTURE review for interviews (ADR 034–040)
- Agent: Claude Code (claude-opus-5-5). User asked for a review of ARCHITECTURE.md: the widest scope each part can justify, without over-engineering, so an interviewer sees the system-design reasoning. Mid-task the user delegated the decisions to the agent and set the portfolio scale (My Dinh–sized stadium, 1M waiting; 249 seats stay the exam demo).
- Findings: a tool list by stage, with no requirements or numbers; the waiting room lacked the random draw and admission mechanism the prototype promises; read path undesigned (cursor open in EVENTS; on NOTIFY, instances had no defined way to learn what changed); NOTIFY in hot transactions serializes commits; the claim-based outbox worker had no S1 consumer and claiming is wrong for broadcast; synchronous attempt writes on the hot path; per-account limit open to write skew; no failover/RPO story (a restore or async failover can resell a seat); weakly justified items (aggregator, cert-manager, Infracost, unverified signatures, observability backends on the measured host); stale "ARCHITECTURE (Platform)" inputs in P03, P07–P10; admin console drawn in S1.
- Changed: docs/ARCHITECTURE.md rewritten; ADR 034 (Accepted, user) and 035–040 (Proposed) added, status notes on 028, 029, 031, ADR note line moved above the table; API, EVENTS, DOMAIN, TESTING synced; phases 03 (inputs, seed, M3.7), 04 (M4.2), 05 (SSE), 06 (sequencer, job table, batched attempts), 07–10 (inputs), 11 (M11.2), 12 (M12.1–M12.5); PROJECT_CONTEXT portfolio line; PROGRESS.
- Evidence checked: NOTIFY's commit-time lock (Recall.ai 2025, DBOS rebuttal: batching avoids it), web search results only.
- Verification: the 4 Mermaid blocks parse with mermaid 11 under jsdom; the checker rejects a broken block. No code or tests touched.
- Not done: diagrams not rendered visually. Human review fields not filled.

## 2026-11-27 — M2.16 event detail
- Agent: Claude Code (claude-sonnet-5-5). User asked for M2.16 (whole milestone: T2.16.1–T2.16.3).
- Added: `events/EventDetailInfo.kt` (status rule + seats left, price range, owned tickets; pure Kotlin), `ui/detail/EventDetailFragment.kt`, `ui/detail/VenueThumbDrawable.kt`, `ui/map/SectionPaths.kt`, `ui/events/CategoryNames.kt`; layouts `fragment_event_detail` (portrait + land), `view_detail_hero`, `view_detail_body`, `view_detail_cta`, `item_detail_info`, `item_detail_rule`; 5 Material icons, 9 backgrounds (+ a landscape variant of the poster shade), colors, dimens, styles, en + vi strings; `EventDetailInfoTest`, 3 tests in `FormatsTest`.
- Modified: `MainActivity` (route → fragment), `MapRenderer` (uses the shared `sectionPath`), `HubAdapter` and `EventsFragment` (shared art factory and category names), `Formats.kt` (`CatalogDates.timeBefore`), placeholder comments.
- Decisions: status precedence owned > sold out > waiting room > on sale; price range and seats left from the seats still AVAILABLE; no ViewModel (nothing changes while the screen is open, like My tickets); the mini map draws outlines and stage only, so the seat map stays the one Canvas with seats; "Back to seat map" and the mini map navigate to the same event's map (NavRules resets to it, i.e. pops); new layouts use start/end padding, not `paddingHorizontal` (API 26+, minSdk 24).
- Errors found and fixed during the work: lint NestedWeights in the landscape layout (moved to a ConstraintLayout guideline); in landscape the camera-cutout inset left a black band beside the poster and the subtitle sat under the navigation bar (insets now pad the poster's text, not the screen); the English waiting-room status wrapped to 3 lines (shortened).
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug` -> BUILD SUCCESSFUL, 155 tests, 0 failures, lint 0 errors. Device CPH2127 (Android 12, en) via adb screenshots and `dumpsys activity top`: portrait top and bottom, landscape, rotation with the screen open, hot event; system back, "Back to seat map" and the mini map return to the map with an empty back stack. Not seen: Vietnamese, "on sale" status, sold out (no event is sold out in the data).
- Human review fields not filled.

## 2026-11-27 — M2.17 waiting room
- Agent: Claude Code (claude-sonnet-5-5). User asked for M2.17 (whole milestone).
- Added: `queue/WaitingRoom.kt` (QueueTicket, QueuePhase, QueueStore, WaitingRoom; pure Kotlin), `data/PrefsQueueStore.kt`, `ui/queue/WaitingRoomFragment.kt`; layouts `fragment_waiting_room` (portrait + land), `view_queue_main`, `view_queue_rules`, `view_queue_top_bar`; icons timer/tab/refresh, stat pill background, dimens, color, style, en + vi strings (prototype wording); `WaitingRoomTest` (8 tests).
- Modified: `MainActivity` (waiting room route; exhaustive `when`), `EventArtDrawable.colorsOf`. Deleted: `PlaceholderFragment`, `fragment_placeholder.xml`, `coming_soon` strings.
- Decisions: timings from the prototype (open 7 s, device check 1.4 s, line 11 s, turn 10 min); the phase is a pure function of the stored ticket and the wall clock, so the place survives rotation, leaving and process death without a ViewModel; back keeps the place, entering the map (admitted or skip) clears it; an expired turn means a new draw; the title is a live region and text is only set when it changes, so the 250 ms tick does not re-announce it.
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug` -> BUILD SUCCESSFUL, 163 tests, 0 failures, lint 0 errors. Installed on CPH2127; not checked on the device (phone locked, not unlocked by the agent).
- Human review fields not filled.
- Follow-up (user feedback, same day): the waiting room now opens the seat map by itself ~2 s after the turn ("Pick seats" still goes at once; only while the screen is visible), and "Skip waiting room (demo)" is removed with its strings. Decisions recorded in phases/02.md: alerts/haptics and opt-in PiP as M2.23, live notification and widget as future work (TODO_HUMAN), seat takeover only on hot events (the featured event is not hot). `./gradlew assembleDebug testDebugUnitTest lintDebug installDebug` -> BUILD SUCCESSFUL, 163 tests, 0 failures, lint 0 errors; not checked on the device (phone locked).

## 2026-11-27 — M2.18 group 1: hold and checkout rules (pure Kotlin)
- Agent: Claude Code (claude-sonnet-5-5). User asked for M2.18, then mid-task to split large milestones into groups; group 1 = pure rules + tests, no UI.
- Added: `booking/Hold.kt` (HoldRules, Hold, LostSeat, HoldResult, OtherBuyers, InventoryChanges), `booking/Checkout.kt` (PayMethod, FormError, CheckoutForm, PriceBreakdown, SeatGroup, CheckoutSession, Bookings), `HoldTest` (9), `CheckoutTest` (9).
- Decisions: partial hold (each seat requested on its own; agent's recommendation, user said "hold at most 4", explicit confirmation pending); conflict chance and suggestion order from the prototype; takeover floor 30% so the 249-seat demo never sells out; the purchase limit counts tickets already bought at hold time (selection on the map unchanged); payment idempotency by fixing the booking id at the first submit.
- Verification: `./gradlew testDebugUnitTest lintDebug` -> BUILD SUCCESSFUL, 181 tests, 0 failures, lint 0 errors. No UI, no device run.
- Human review fields not filled.

## 2026-11-27 — M2.18 group 2: hold on the map, checkout countdown, other buyers
- Agent: Claude Code (claude-sonnet-5-5). User: "continue do group 2".
- Added: `data/LiveInventory.kt`, `ui/checkout/CheckoutFragment.kt`, `ui/checkout/CheckoutViewModel.kt`, `layout/fragment_checkout.xml`, `layout/item_checkout_row.xml`, en + vi strings; tests `CheckoutViewModelTest` (4), `StadiumViewModelTest` (+5), `NavRulesTest` (checkout route round trip, malformed checkout routes).
- Modified: `BookingRepository` (observable StateFlow), `StadiumViewModel` (`baseOffers`, `applyOffers`, `selectNearest`, `requestHold`; statuses now follow the live offers), `SeatMapFragment` (hold button, live inventory collector, other-buyers ticker), `StadiumMapView.flash`, `Route.Checkout`, `MainActivity`, `EventDetailFragment` + `HubData` (live seat counts). Removed string `hold_not_available`.
- Decisions: the hold half of T2.18.2 moved into group 2 (a hold needs a screen); seats go back exactly once, from `onCleared` (back/up/stack reset, with a toast) or at expiry (dialog); the hold lives in the route so it survives process death and is re-asserted then; takeovers and holds are in-memory simulation, bookings are user data; hold and takeover messages use long toasts, seat rejections stay short.
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug` -> BUILD SUCCESSFUL, 190 tests, 0 failures, lint 0 errors; installed on CPH2127; one screenshot showed the takeover flash on a hot event. Hold → checkout → back not driven on the device (the user was using the phone).
- Human review fields not filled.

## 2026-11-27 — M2.18 group 3 + T2.18.7: checkout form, idempotent pay, stored bookings, lost-seat feedback
- Agent: Claude Code (claude-sonnet-5-5). User: "complete M2.18, all the available tasks".
- Added: `data/BookingCodec.kt`, `layout/view_lost_notice.xml`, icons card/wallet/verified/warning, en + vi strings; `BookingCodecTest` (2).
- Modified: `CheckoutViewModel` (form state, `pay`/`completePayment`, `SeatHolds.buy`), `CheckoutFragment` + `fragment_checkout` (form, bottom bar with total + Pay, IME inset, back blocked while paying), `BookingRepository` (persisted, `add`), `Route.Checkout.requested`, `NavOp.ResetAndPush` + `Navigation.showPurchase` + `MainActivity`, `UiState` (`lostIds`, `lostSeats`, `pendingHold`), `PendingHold` in `booking/Hold.kt`, `StadiumViewModel` (`pickInstead`, `dismissLost`, `requestHold(snapshot…)`, `continueHold`, `abandonHold`; `selectNearest` removed), `SeatMapFragment` (notice, dynamic peek, "Hold N seats", partial dialog). Removed 6 toast strings replaced by the notice/dialog. Tests: `CheckoutViewModelTest` +4, `StadiumViewModelTest` +9/−2, `NavRulesTest` updated.
- Decisions: payment completion runs in the fragment (1.3 s) and is resumed from the saved booking id, so the ViewModel needs no coroutine test library; the countdown does not expire a payment already accepted (prototype); the demo booking stays and paid bookings are added to it; JSON via org.json (ADR 024) for storage; after paying, tickets open over a cleared stack (Flow: "checkout → ticket → back to the map"); lost seats are never suggested for one another; the hold uses the selection at the tap, not at the server answer.
- Errors found and fixed during the work: a suggestion could be another lost seat before the inventory update arrived (failing test); the peek height would not shrink when the notice is hidden (GONE fires no layout change); 3 lint PluralsCandidate + 2 RtlSymmetry warnings in new strings/layouts.
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug` -> BUILD SUCCESSFUL, 203 tests, 0 failures, lint 0 errors. No device attached: not installed, not seen.
- Human review fields not filled.
- Follow-up (user, same day: "app crashes when I tap a seat just as someone locks it"): `logcat -b crash` on CPH2127 showed the crash was inflating the checkout screen, not the tap: `ic_wallet.xml` (copied from the prototype's SVG) used packed arc flags (`a2 2 0 01-2-2`), which Android 12's native PathParser rejects, so every successful hold crashed. Fixed the path; added `VectorPathTest` (every drawable's path commands have whole argument groups; fails on the old path) and declared `src/main/res` a unit-test input so resource changes re-run it. `./gradlew assembleDebug testDebugUnitTest lintDebug` -> BUILD SUCCESSFUL, 204 tests, 0 failures, lint 0 errors. Device (agent, adb): 242 rapid taps on seats of a hot event while other buyers took seats: no crash; lost-seat notice + "Pick … instead" + "Hold 1 seat" → checkout; empty-form errors; double-tapped Pay → one booking stored, My tickets over the map, back → map. Not seen: partial-hold dialog, rotation during payment, Vietnamese.

## 2026-11-27 — M2.18 review and fixes
- Agent: Claude Code (claude-sonnet-5-5). User: "review M2.18", then "fix it; then M2.18 counts as done".
- Review (code + device CPH2127): (1) confirmed on device: tapping Hold then Home within the ~1 s round trip held the seats with no checkout (navigation dropped while the state was saved), seats locked until the process died; (2) the featured event's demo ticket made the 4th selected seat unholdable; (3) a payment resumed after process death past the hold time booked seats no longer held; (4) expiry dialog leaked on rotation; (5) new 4-part checkout routes refused old 3-part ones; (6) "Seats 4" for one seat, name hint cut off.
- Fixes: `SeatMapFragment` applies the hold answer inside `lifecycle.withStarted`; `UiState.ownedTickets/seatsAllowed`, `StadiumViewModel.setOwnedTickets` (from `BookingRepository.flow`), limit messages say how many are left; `SeatHolds.hold` returns Boolean, `LiveInventory.tryHold`, `CheckoutViewModel.completePayment` re-holds or releases (expiry dialog); `expiredDialog` dismissed in `onDestroyView`; `Route.decode` accepts 3 parts; plural `checkout_seat_group`, shorter `checkout_name_hint` (en + vi). Tests: +1 `StadiumViewModelTest`, +1 `CheckoutViewModelTest`, +1 `NavRulesTest` (207 total).
- Decision: option (a) for (2), chosen by the agent (user asked for the fixes without choosing): the map selection limit is the event limit minus tickets owned; reversible.
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug` -> BUILD SUCCESSFUL, 207 tests, 0 failures, lint 0 errors. Device: Hold → Home → return shows checkout; 4th seat refused on the featured event; checkout text; no crashes. Not seen: the resumed-payment path (needs process death mid-payment), Vietnamese.
- Human review fields not filled.

## 2026-11-27 — T2.18.8 remove named tickets and email
- Agent: Claude Code (claude-sonnet-5-5). User: real festivals do not check ID against the ticket ("maybe just for the age"), plan to remove it, "remove the gmail field too", then "do T2.18.8".
- Changed: `CheckoutForm` (method + consent only; `FormError.NOT_AGREED` only), `Booking` (no `holderName`), `DemoBooking`, `BookingCodec` (stops writing the name, ignores an old one), `CheckoutViewModel`/`CheckoutFragment` (no name/email binding, errors or IME padding; scroll to consent on an invalid Pay), `fragment_checkout.xml` (section removed), rule card ids/strings `*_named_*` → `*_limit_*` on event detail and waiting room, consent text, en + vi; tests `CheckoutTest`, `CheckoutViewModelTest`, `BookingCodecTest`, `EventDetailInfoTest`.
- Decisions: the verified-account card stays (it explains the per-account limit); old stored bookings keep loading; no age check (no age-restricted events in the data).
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug` -> BUILD SUCCESSFUL, 205 tests, 0 failures, lint 0 errors. Device CPH2127 (en): checkout, consent error, payment → My tickets, old bookings, event detail rule. Not seen: Vietnamese, waiting room rule.
- Human review fields not filled.

## 2026-11-27 — M2.19 tickets (pass, QR, route, calendar)
- Agent: Claude Code (claude-sonnet-5-5). User: "do M2.19"; mid-task: "why does the route guide show Paid / Order?" → both removed.
- Added: `booking/Pass.kt` (TicketCodes, QrWindow, CalendarEntry + iCalendar text), `booking/QrCode.kt` (zxing encoder wrapper), `ui/pass/` (PassFragment, PassAdapter, QrDrawable, RouteMapDrawable), layouts `fragment_pass`, `item_pass`, `item_pass_fact`, `item_pass_step`, `item_pass_action`, 11 backgrounds, styles PassBand*, colors `qr_dark`/`route_venue`, en + vi strings; `CatalogDates.weekday`; dependency `com.google.zxing:core` 3.5.4 (ADR 041, Proposed); `PassTest` (6).
- Modified: `Route.Pass`, `NavRules.afterPurchase(eventId, bookingId)` → pass over the map, `Navigation.showPurchase`, `MainActivity`, `CheckoutFragment`, Tickets/Events open a booking's pass; `NavRulesTest`.
- Decisions: QR payload = ticket code + 30 s window (prototype), error correction M; no ViewModel (read-only screen; page, turned cards and enlarged code in saved state); calendar via `ACTION_INSERT` with .ics share fallback; route map is a drawable (the seat map stays the only Canvas with seats); card ≤ 440 dp via ConstraintLayout max width.
- Errors found and fixed during the work: escape sequences lost in generated Kotlin (fixed by writing backslashes explicitly); `bindingAdapterPosition` missing in the bundled RecyclerView; "FL-C" cut off (autosize); enlarged code overflowing in landscape (side-by-side layout, re-sized on inset changes); card too wide in landscape (width computed before attach → ConstraintLayout max width); pager restored between pages after rotation (pager state saving off, page restored by the fragment); nested-weights and other new lint warnings.
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug` -> BUILD SUCCESSFUL, 211 tests, 0 failures, lint 0 errors. Device CPH2127 (en): see PROGRESS handoff. Not done: camera scan, Vietnamese, calendar event creation (chooser only).
- Human review fields not filled.

## 2026-11-27 — M2.23 G1: seat-map haptics (T2.23.6)
- Agent: Claude Code (claude-sonnet-5-5). User dropped M2.20, asked to split M2.23 into PR-sized groups (200–300 lines, never 1k+; #33 and #37 had been ~1.1k and ~2k), then "do G1".
- Added: `selection/TapFeedback.kt`, `TapFeedbackTest`. Modified: `StadiumMapView` (`feel`), `SeatMapFragment` (feel on every seat tap result). ~60 changed lines of code and test.
- Decisions: pure mapping so the rule is tested; Android 11+ CONFIRM/REJECT, older KEYBOARD_TAP/LONG_PRESS; no flag that ignores the system setting; feedback before the toast.
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug` -> BUILD SUCCESSFUL, 212 tests, 0 failures, lint 0 errors. Device: touch feedback off on CPH2127, no app vibration in `dumpsys vibrator_manager` (expected); "on" not tested.
- Human review fields not filled.

## 2026-11-27 — M2.23 G2: alert rule + your-turn buzz (T2.23.1, T2.23.2)
- Agent: Claude Code (claude-sonnet-5-5). User: "lgtm, do G2".
- Added: `alerts/Alerts.kt`, `AlertsTest` (3), `data/PrefsAlertMarks.kt`, `ui/Buzzer.kt`; VIBRATE permission. Modified: `WaitingRoomFragment` (fire once per place at the turn). ~140 changed lines.
- Decisions: subject key = event + join time (a new draw is a new place and may buzz again); marks in a separate prefs file instead of inside the queue ticket; silent ringer → no buzz, vibrate-only/normal → buzz; plain waveform (not a touch haptic) so it is felt with touch vibration off.
- Correction: after G1 I told the user Android drops tap haptics when touch feedback is off; the vibrator log shows the app's CLICK/DOUBLE_CLICK were sent at 19:18 and not felt — likely muted by ColorOS for touch usage. Told the user.
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug` -> BUILD SUCCESSFUL, 215 tests, 0 failures, lint 0 errors. Device: turn buzz in `dumpsys vibrator_manager`; no crash. Not checked: feeling it, rotation after the turn.
- Human review fields not filled.
- Follow-up (user: the turn buzz is too weak; it decides whether the customer can buy): `Buzzer` now plays 500/150/500/150/1000 ms at full amplitude (`hasAmplitudeControl`) with ALARM usage (VibrationAttributes on 33+, AudioAttributes below); the first version had been logged as TOUCH usage on CPH2127. Lint NewApi fixed with `@RequiresApi(O)`. `./gradlew assembleDebug testDebugUnitTest lintDebug` -> BUILD SUCCESSFUL, 215 tests, 0 failures, lint 0 errors. Device: ALARM vibration 19:25:34–36.8, amplitude 1.0.

## 2026-11-27 — M2.23 G3: hold alerts (T2.23.5)
- Agent: Claude Code (claude-sonnet-5-5). User: "lgtm, do G3".
- Modified: `Hold` (`inLastMinute`, `alertId`), `Buzzer` (LAST_MINUTE, SEAT_TAKEN patterns), `CheckoutFragment` (once-only last-minute buzz), `SeatMapFragment` (seat-taken buzz while browsing and on a lost hold race), `HoldTest` (+1). ~60 changed lines.
- Decisions: last minute = 1..60 s left while the checkout is open (not after Pay or expiry); seat-taken alerts follow events that are already reported once, so they use no stored mark.
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug` -> BUILD SUCCESSFUL, 216 tests, 0 failures, lint 0 errors. Device: both alerts in `dumpsys vibrator_manager` (ALARM usage) at the right moments; one last-minute alert after rotating; no crash.
- Human review fields not filled.

## 2026-11-27 — M2.23 G4: opt-in picture-in-picture for the waiting room (T2.23.3, T2.23.4)
- Agent: Claude Code (claude-sonnet-5-5). User: "do G4".
- Added: `view_queue_pip.xml`, `ic_pip.xml`, strings (en + vi). Modified: manifest (`supportsPictureInPicture`), waiting-room layouts (ids on the top bar include, the PiP view), `view_queue_main.xml` (button), `WaitingRoomFragment` (button, PiP availability check, compact view, no auto-open while in PiP). ~170 changed lines.
- Decisions: no `configChanges` (would change rotation for every screen); auto-enter explicitly off; button hidden when unsupported or disallowed and at the turn; in PiP the turn is shown and buzzed, the map opens after the user expands.
- Lint: PictureInPictureIssue answered with `setSourceRectHint` + `setAutoEnterEnabled(false)`; MergeRootFrame suppressed (root needs an id).
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug` -> BUILD SUCCESSFUL, 216 tests, 0 failures, lint 0 errors. Device: see PROGRESS. Not seen: PiP during the in-line phase, landscape, Vietnamese.
- Human review fields not filled.
- Follow-up (user: the PiP window is too big, use another design): aspect 2:1 instead of 1:1 and a horizontal bar (40 dp ring left, label + place/countdown right). Build/tests/lint unchanged (216 tests, 0 errors). Device: bar about half the old height; countdown and "Your place #136" readable.
- Follow-up 2 (user: still too big, make it just small enough): the window size is set by the system; SystemUI reports `mMinEdgeSize=216` px (108 dp) for the shorter side, and by AOSP's PipBoundsAlgorithm 16:9 gives the smallest default (shorter side at the minimum, longer side shortest). Aspect 16:9, bar padding 10 dp. Device: pinned bounds 384 × 216 px (was 432 × 216 at 2:1, 312 × 312 at 1:1); content fits. Build/tests/lint unchanged.
- Follow-up 3 (user: if it cannot be smaller, use the space): the bar now also shows the event title and one line per phase (people waiting / "~N min · X ahead" / "Expand to pick seats"); strings `queue_pip_line`, `queue_pip_ahead`, `queue_pip_expand` (en + vi). Build/tests/lint unchanged (216 tests, 0 errors, 20 warnings). Device: in-line and turn states seen in the window.

## 2026-11-27 — Phase 03 review and task breakdown (docs only)
- Agent: Claude Code (claude-opus-5-5). User: "review docs/phases/03.md and decompose the milestones into feasible tasks (max 200-300 lines)… review again whether phase 03 is enough".
- Findings: no backend language decision; no OpenAPI file although M3.3 depended on one; seat order shared by server bitmap and client generator had no shared test; status names collided (app LOCKED = server HELD); pricing model undefined (app listings are a PoC); M3.5 underestimated (catalog read synchronously at ~6 call sites); device ↔ local backend wiring and debug-only cleartext missing; Gradle Play Publisher blocked; M3.7 independent of the backend.
- User decisions: Rust backend (ADR 042, after the agent showed cross-language cost is maintenance-only); 03a/03b split; rename states to AVAILABLE/HELD/SOLD/BLOCKED; pricing = categories over seat groups (ADR 044, based on Ticketmaster help pages and BIGBANG My Dinh 2026 price categories); public-source mindset, client untrusted, OkHttp without Retrofit (ADR 043).
- Changed: `docs/phases/03.md` (rewritten), `docs/ADR.md` (+042–044, ADR 022 amended), `docs/DOMAIN.md`, `docs/API.md`, `docs/ARCHITECTURE.md`, `docs/ROADMAP.md`, `docs/PROGRESS.md`, `PROJECT_CONTEXT.md`, `CLAUDE.md`. Memory: user languages, server source of truth.
- Verification: none needed (docs only); no build run.
- Human review fields not filled.
- Follow-up (user: "backend/ only has ticketing? fix it now for the future"): `backend/` = one Cargo workspace for every Rust deployable (`services/<name>/` binary + image each; `crates/` for `ticketing-*` modules and shared `platform`/`contracts`/`testkit`); top-level `services/` dropped; `lake-sink` config in `infra/`; `loadgen/` stays separate. Updated ADR 042, ARCHITECTURE Appendix C, `docs/phases/03.md` (T3.1.1, T3.1.2, T3.3.2), CLAUDE.md. Docs only.
- Follow-up (user review of risks): repo-local `git config user.email` set to the GitHub noreply address (history not rewritten; user accepts it); `/design/` added to `.gitignore` (stays local); reminder "measured vs designed" added to TODO_HUMAN; P04 M4.0 privacy research (Law 91/2025/QH15, Decree 356/2025/NĐ-CP, GDPR, Play User Data policy) added. Docs/config only.
- Follow-up (user agreed): P03 drops Testcontainers; integration tests use `DATABASE_URL` + `#[sqlx::test]` (Compose locally, GitHub Actions service container in CI); Testcontainers deferred to P06/P12 tests that stop/restart the database. Updated ADR 042, phase 03/04, ARCHITECTURE, TESTING.
- Follow-up: identity provider choice added to P04 M4.0 research scope (user agreed).
- Follow-up: ID rules recorded in API.md (natural venue/section/seat ids scoped to layoutVersion, never parsed; prefixed UUIDv7 for event/reservation/order/payment/ticket/account; QR = signed token); T3.0.2 references them (user agreed).
- Follow-up (objective review of phase 03, user accepted): fixed immutable caching on unversioned URLs (now `/venues/{id}/layouts/{v}`, `/events/{id}/pricing/{v}`); migrations schema-only + idempotent `seed` binary with relative dates; `layout` row as the only geometry source with `expand_seats`, one `resolve_categories` SQL function; server mode read-only in P03; venue timezone, DRAFT → 404, cursor pagination; Android CI also on `contracts/fixtures/**`; `HELD_BY_ME` added; migrator/app DB roles; layout schema designed for the server; generator script + checksum rule; Trivy blocks PRs, scheduled scan opens issues; CodeQL Kotlin job filtered to `android/**`; M3.5 reordered so the offline mock is a source of contract payloads; PR size rule relaxed (guide, not cap). Updated phase 03, API.md, ADR 044, DOMAIN, PROGRESS.

## 2026-11-27 — Selection sheet as a receipt (T2.22.7)
- Agent: Claude Code (claude-opus-5-5). User: "the bottom sheet looks crude and ugly; make it receipt style; why click the locate icon when I could click the row".
- Changed: `item_selected_seat.xml` (receipt line: seat + tier, price at the end with tabular figures, small ×; whole row clickable), `SelectedSeatAdapter.kt` (row tap → locate, TalkBack action "Show on map"), `fragment_seat_map.xml` + `layout-land/` (header = count over total, dashed tear line reusing `bg_pass_perforation`), `SeatMapFragment.kt`, strings en/vi (`sheet_count`, `sheet_item_seat`, `sheet_locate_action`; removed `sheet_summary`, `sheet_item_detail`, `sheet_locate_desc`), removed `ic_locate.xml`.
- Verification: `./gradlew assembleDebug lintDebug testDebugUnitTest` success; installed on CPH2127; screenshots: empty sheet, 3 seats expanded, tap on a line collapses and zooms to the seat.
- Human review fields not filled.

## 2026-11-27 — Selection sheet: scaling check, grouped variant, redesign options (T2.22.7)
- Agent: Claude Code (claude-opus-5-5). User: "what if the limit is more than 4 seats?"; then "not so good"; then "research and propose a new design for that part; big changes are fine; verify it yourself via HTML (no phone)".
- Scaling check on device with a temporary `purchaseLimit` 12 (restored): the sheet stops at 60% height, but one row per seat is too long; a swipe inside the list collapsed the sheet instead of scrolling (not investigated yet).
- Built v2 (pure-Kotlin `UiState.selectedGroups` by zone/type/price with `SelectedGroupsTest`, chips per seat); build + lint + 219 tests pass; user rejected the look (repeated tier titles, oversized chips).
- Research: Baymard (event ticketing, checkout totals), NN/g (bottom sheets, order summaries), Stripe, FTC fee rule (all-in pricing for live-event tickets since 2025-05-12), cinema/bus seat-selection case studies.
- Output: design canvas "Sheet chọn ghế — 3 phương án" (agent artifact): A ticket stubs (recommended), B receipt, C map-echo badges; 15 frames built from real device screenshots (status bar masked) and catalog prices (fee rounded like `Checkout.kt`). Verification: every frame rendered with headless Brave over CDP and inspected; fixed see-through sheet, wrapped zone names, clipped suggestion stub, invisible receipt edges, glyph covering seat numbers.
- Human review fields not filled.

## 2026-11-28 — Selection sheet option A, task 1: total bar + ticket cards (T2.22.7a)
- Agent: Claude Code (claude-opus-5-5). User: "chốt A · 10 vé · mở (giả định giới hạn 10)" (choose option A); then "don't run the emulator, the device is attached".
- Plan: option A split into four PR-sized tasks (7a total bar + ticket cards, 7b tray of stubs, 7c lost seat in tray + undo, 7d landscape row); this session did 7a only.
- Changed: `view_total_bar.xml`, `view_selection_sheet.xml` (shared includes; NestedScrollView with weight so the list scrolls inside the capped sheet), `item_ticket_card.xml`, `TicketCardAdapter.kt`, `SeatMapFragment.kt` (peek = handle + notice + bar, bar takes the nav inset, totals with `PriceBreakdown`), `UiState.SelectedSeat.type`, strings en/vi, drawables, `styles.xml`; removed the v1/v2 adapters, layouts and test, the floating selection chip and `bg_selection_chip`.
- Verification: `./gradlew assembleDebug lintDebug testDebugUnitTest` success (216 tests); device CPH2127 screenshots: empty, 2/3/4 seats, expanded, ticket tap → locate, remove, scroll with 4 tickets, landscape, rotation both ways. Fixed on the device: caption cut off in English, tear line not drawn (2dp view + faint colour).
- Human review fields not filled.

## 2026-11-28 — Mascot "Yotsu": drafts, in-app mock-ups, empty state (M2.24, T2.24.1)
- Agent: Claude Code (claude-opus-5-5). User: asked whether a mascot (third-party reference image) could be used; then "a four-leaf clover theme instead?", "option B looks ok, keep improving", "how does it look in the project?", "1, 3, 4 ok; add some motion", "integrate it into the app".
- Advice: do not use the reference character (third-party IP, Play Store risk); make an original one in the brand palette, outside the map Canvas.
- Drafts (headless Brave renders): options A/B, B v2 (turnaround, poses, size and monochrome tests), in-app mock-ups on real device screenshots (status bar masked), motion draft in SMIL; files in `assets/brand/mascot/` (uncommitted).
- Changed: `res/drawable/yotsu_curious.xml` (generated from the draft), `res/drawable/yotsu_curious_animated.xml`, `res/animator/yotsu_{breathe,blink,sway,tilt,bob}.xml`, `ui/MascotMotion.kt`, `res/layout/item_hub_empty.xml`, `ui/events/HubAdapter.kt`; docs: phase 02 M2.24, PROGRESS.
- Verification: `./gradlew assembleDebug lintDebug testDebugUnitTest` success (216 tests); installed on CPH2127; "No matching events" screenshots show the mascot, two frames differ.
- Side effects on the device while driving it by adb: one relaunch cleared a 2-seat selection on the map; a home-screen screenshot was deleted unseen by anyone else.
- Human review fields not filled.

## 2026-11-28 — Mascot "Yotsu": Events header and waiting room (T2.24.2, T2.24.3)
- Agent: Claude Code (claude-opus-5-5). User: "do all the mascot task groups"; mid-task: "not quite right, it should sit on the search bar".
- Changed: generator extended to three poses (curious, wave, waiting); `yotsu_wave*.xml`, `yotsu_waiting*.xml`, animators `yotsu_wave`, `yotsu_look`, `yotsu_sway_slow`; `MascotMotion.show`; `fragment_events.xml` (search bar wrapped in a frame, mascot on its top edge, portrait only), `EventsFragment.kt`; `view_queue_main.xml` + dimens (mascot on the ring edge), `WaitingRoomFragment.kt` (hop on place drop, ≤ every 4 s, waving pose at the turn).
- Verification: `./gradlew assembleDebug lintDebug testDebugUnitTest` success (216 tests); CPH2127 screenshots: wave burst on Events (header corner, then on the search bar), full waiting-room run on Sóng Âm (30 frames).
- Side effects on the device: navigated between events (hoops, Sóng Âm) to restart the waiting room; a Sóng Âm queue ticket was used up.
- Human review fields not filled.

## 2026-11-28 — Fix: event cards drawn over the Events header while scrolling (M2.24 follow-up)
- Agent: Claude Code (claude-opus-5-5). User: on the Events tab, cards sometimes drew over the chips while scrolling, and over the search bar and header on fast flings (the mascot stayed on top).
- Cause: #43 set `clipChildren="false"` on the root of `fragment_events.xml` so the mascot could overhang the search bar; that also stopped the RecyclerView's cards from being clipped to the list.
- Changed: `res/layout/fragment_events.xml`: header + search bar wrapped in their own `clipChildren="false"` group; the root clips again. Landscape layout was never affected.
- Verification: `./gradlew installDebug lintDebug testDebugUnitTest` success; CPH2127 screenshots after a slow scroll and during a fast fling: cards cut off below the chips, mascot intact.
- Human review fields not filled.

## 2026-11-28 — Portrait price filter as a chip (T2.22.8)
- Agent: Claude Code (claude-opus-5-5). User: "the Price block seems to take a lot of space?"; offered A (compact in place, recommended) or B (chip + sheet); user: "try option B".
- Changed: `res/layout/fragment_seat_map.xml` (chip row replaces the inline price block; Clear moved there), `res/layout/view_price_sheet.xml` (new), `ui/map/PriceFilterBinder.kt` (new: label + slider, shared by the landscape panel and the sheet), `ui/map/SeatMapFragment.kt` (chip render, `BottomSheetDialog` with no dim), `ui/StadiumViewModel.kt` (`clearPriceRange`), strings en + vi, `StadiumViewModelTest` (+1 test); docs: phase 02 T2.22.8.
- Verification: `./gradlew assembleDebug lintDebug testDebugUnitTest` success, 217 tests; lint: one `InflateParams` (dialog content) suppressed, two older warnings in `layout-land/fragment_seat_map.xml`, a file not changed here. CPH2127: chip, sheet, live drag, ×, Clear, tap outside. One fast `input swipe` closed the sheet without changing the range; not seen again in two later tries.
- Not checked: rotation (`settings put` refused by the device), Vietnamese.
- Human review fields not filled.

## 2026-11-28 — Events as the start screen (T2.14.6, first logged as T2.14.5, an ID already in use)
- Agent: Claude Code (claude-opus-5-5). User: "fuck the main screen as the seat selection. let it be the events." Agent raised PDF §1 ("the main screen is a map drawn on Canvas") and offered three options; user chose "Events start, map pushed".
- Changed: `nav/Route.kt` (NavOp `PopTo`/`ToRoot`/`ResetAndPush(top)`; `open` takes the back stack; `pick` returns a route; `MapBack.BACK_TO_EVENTS`), `MainActivity.kt` (Events root, map pushed, stack read from entry names), `ui/Navigation.kt` (`showPurchase(bookingId)`, `currentMap`/`MapInfo`/`RouteScreen` removed), `EventsFragment` (tickets button, no switch dialog), `SeatMapFragment`, `CheckoutFragment` and four screens (no `RouteScreen`), `fragment_events.xml` portrait + landscape, strings en + vi (switch dialog, `cancel` removed), `data/LastEventStore.kt` deleted, `NavRulesTest`; docs: phase 02, PROGRESS.
- Verification: `./gradlew assembleDebug lintDebug testDebugUnitTest` success, 214 tests; lint: nothing new; CPH2127 cold start screenshot shows Events with the tickets button.
- Not checked: back paths, purchase flow, rotation on the device.
- Human review fields not filled.

## 2026-11-28 — Remove resale and VIP ticket types (T2.19.7)
- Agent: Claude Code (claude-opus-5-5). User: "why do we need to classify resale seats? sell them at the normal price… the user should be 100% responsible for what they buy; exchanging tickets by sending the QR seems more reasonable." Agent explained where resale came from (design prototype, face-value rule of 2026-11-25), noted the rotating QR conflicts with sending a QR, offered A (static QR, share it) or B (keep rotating QR, in-app transfer); user: "lam B". Mid-task: "fuck the VIP. remove it".
- Changed: `assets/data.json` (78 resale + 24 vip listings → standard, prices kept), `model/Catalog.kt`, `ui/map/MapRenderer.kt` (resale ring, VIP star, their paints/constants), `ui/LegendBinder.kt`, `ui/TicketCardAdapter.kt`, `ui/pass/PassFragment.kt` ("Resell" action removed), `ui/detail/EventDetailFragment.kt` (rule `ruleOwn`), `booking/Checkout.kt` (doc), layouts `view_legend.xml`, `view_detail_body.xml`, `fragment_pass.xml`, colors, strings en + vi, drawables `ic_type_resale`, `ic_type_vip`, `ic_swap` deleted; tests `FilterStateTest`, `StadiumViewModelTest`, `InventoryBuilderTest`, `CatalogParserTest`, `EventDetailInfoTest` (VIP/RESALE → ACCESSIBLE); docs: phase 02 (decision, T2.19.7, T2.19.8 planned), PROGRESS.
- Verification: `./gradlew assembleDebug lintDebug testDebugUnitTest` success, 214 tests; lint: no new warnings; CPH2127 screenshot of the expanded legend on Giao hưởng Mùa Đông.
- Not checked: rules card, checkout and pass text on the device; Vietnamese; landscape legend.
- Human review fields not filled.

## 2026-11-28 — Event info from the Events screen (T2.14.7)
- Agent: Claude Code (claude-opus-5-5). User: "Events seems to have no way to view event info?" (a gap left by T2.14.6: cards went straight to the map).
- Changed: `ui/events/EventsFragment.kt` (card → `Route.EventDetail`), `ui/detail/EventDetailFragment.kt` (`chooseSeats` via `NavRules.pick`), `nav/Route.kt` (`NavOp.ReplaceTop`; map pushed when none is open, replaces the waiting room; waiting room of an open map pops to it; `MapBack.LEAVE`), `MainActivity.kt`, `ui/map/SeatMapFragment.kt` (doc), `res/layout/view_detail_cta.xml` (`ctaChooseSeats`), strings en + vi ("Choose seats" / "Chọn ghế"), `NavRulesTest` (+2 tests, 3 updated); docs: phase 02, PROGRESS.
- Verification: `./gradlew assembleDebug lintDebug testDebugUnitTest` success, 216 tests; lint: no new warnings; CPH2127 path driven with adb and checked by view ids after each step (listed in T2.14.7). First run back from the map skipped the detail (map reset the stack); changed so back returns to the detail.
- Not checked: hot event through the waiting room on the device; landscape; Vietnamese.
- Human review fields not filled.


## 2026-11-28 — Threat model (P03 T3.0.1)
- Agent: Claude Code (claude-opus-5-5). User: "do M3.0"; started with T3.0.1, stopping for review before T3.0.2.
- Changed: `docs/ARCHITECTURE.md` (Security → Threat model: assets, actors, trust boundaries B1–B14 with control and task, DB roles, secrets, accepted risks, gaps), `docs/phases/03.md` (T3.0.1 ticked; T3.2.1 + body cap/timeout; T3.1.3 + immutability for the app role), `docs/TODO_HUMAN.md` (branch protection, 2FA), PROGRESS.
- Verification: manual check that each boundary names a control and a task from phases 03–12; no build (docs only).
- Not checked: no phase file yet holds an origin rate limiter (proposed for M4.1, not added).
- Human review fields not filled.

## 2026-11-28 — Contracts and fixtures (P03 T3.0.2, T3.0.3)
- Agent: Claude Code (claude-opus-5-5). User: "just complete M3.0".
- Changed: `contracts/openapi.yaml`, `contracts/.spectral.yaml`, `contracts/fixtures/` (`sky-arena.layout.json`, `sky-arena.seats.txt`, `stadium-40k.layout.json`, `manifest.json`, `README.md`), `contracts/tools/` (`layoutlib.py`, `fixtures.py`, `gen_stadium.py`), `.gitignore`; docs: phase 03, API.md (TypeID event ids, contract pointer), PROGRESS.
- Design: layout is server-native (explicit gate points, tiers with `standing`, `geometry` oneOf grid/arc, `seatCount`); Sky Arena converted once from `data.json` by a scratch script (bounds there are [x, y, w, h]); stadium rows store computed `rowSeats` so clients never redo the arc math.
- Verification: jsonschema validation of refs, examples and both fixtures; demo-hall example cross-checked (8 seats, runs sum, bitmap `5AA=` = E4 00); fixture check passes and fails on tampering.
- Not checked: Spectral lint (could not download it); Android/Rust consumers (T3.5.2, T3.2.3).
- Human review fields not filled.

## 2026-11-28 — Arena in the round for basketball (P02 T2.25.1)
- Agent: Claude Code (claude-opus-5-5). User: "android đang không hỗ trợ nhiều loại layout sân … tại sao trận bóng rổ lại sử dụng cái layout sân khấu?"
- Changed: `assets/data.json` (venue `orbit-dome`, `ev-hoops` venue + listings), `model/SectionOutline.kt` (`StageKind`), `data/CatalogParser.kt` (`stage.kind`), `ui/map/MapRenderer.kt` (court + markings), `res/values/colors.xml` (`map_court`, `map_court_line`), `booking/Booking.kt` (gate angle wraps around); tests: new `AllVenuesTest`, `BookingTest` (+1), single-venue tests now ask for `sky-arena`; docs: phase 02 M2.25, ADR 045, PROGRESS.
- Design: venue added by a scratch script (the prototype `gen_data.py` is not in this checkout), deterministic listings (seed 20261128) in the old hoops price bands; all-arc bowl so no new section kind; court markings scaled from FIBA dimensions.
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug` → 221 tests, 0 failures; lint 17 issues, same count as before the change. Installed on device b0207a4b; screenshot of the map and the event detail.
- Not checked: mini map (detail) and route map (pass) on the dome; landscape.
- Human review fields not filled.

## 2026-11-28 — Brand: logo mark, logotype, banners
- Agent: Claude Code (claude-opus-5-5). User: picked "S nghiêng" from `launcher-fit.html`, asked for banners; then "the old banners are garbage, you are biased by them", "feels AI-generated, the type is not good", shared a reference brand board, "drop the mascot from banner and logo", "the logo still needs a ticket element", "banner = just the logotype like logotype-study", "logo: four leaves, maybe ticketised", picked the notched square, "the tear line is ugly", "add something about the project", chose option B (pitch in the centre).
- Changed: `assets/brand/kit/` (logotype.js, clover.js, export.mjs, README, two study pages, fonts: Barlow Condensed, Inter, OFL); generated `assets/brand/logo/*`, `assets/banners/github-social{,-dark}-1280x640.*`, `assets/banners/readme-1600x400.*`, `assets/play-store/{icon-512,feature-1024x500}.*`; removed old banners, `assets/master/`, `assets/brand/lockup*.svg`, play-store icon source; docs: PROGRESS (decision, handoff).
- Design: custom monoline logotype whose bowls share one rounded square; mark = rounded square, half-circle notches mid-side, pitch cut out (even-odd path); text converted to paths with opentype.js so SVGs need no font; PNGs rendered by headless Brave over CDP.
- Verification: export run twice (10 SVG + 10 PNG); renders inspected; first PNG pass captured scrollbars, fixed by hiding page overflow and re-exported.
- Not checked: launcher icon on a device (not built yet); Play Console acceptance of the graphics.
- Human review fields not filled.

## 2026-11-28 — Brand in README and launcher icon
- Agent: Claude Code (claude-opus-5-5). User: "use it in README.md and the app icon".
- Changed: `assets/brand/kit/export.mjs` (writes the adaptive icon vectors, `mipmap-anydpi-v26` XML and legacy PNGs into `android/app/src/main/res`; removes the template `.webp`); `res/drawable/ic_launcher_{background,foreground,monochrome}.xml`, `res/mipmap-anydpi-v26/ic_launcher{,_round}.xml`, `res/mipmap-*/ic_launcher{,_round}.png`; README banner line.
- Design: mark at 48 of 108 dp (first try 58 nearly filled the icon and touched the safe circle); monochrome layer = white mark for themed icons; PNG instead of WebP so the export needs no converter.
- Verification: `./gradlew assembleDebug lintDebug testDebugUnitTest` exit 0, no icon lint issues; circle/squircle/square masks rendered with headless Brave and inspected.
- Not checked: icon on a device launcher (no device attached).
- Human review fields not filled.

## 2026-11-28 — Spectral lint of the read API contract (P03 T3.0.2)
- Agent: Claude Code (claude-sonnet-5-5). User: "do T3.0.2".
- Changed: `contracts/openapi.yaml` (pricing `runs` tuple: `items: false` → `items: {type: integer}`); docs: phase 03 (T3.0.2 ticked), PROGRESS.
- Design: keep the 3.1 tuple (`prefixItems`, `maxItems: 2`) and satisfy Spectral's `array-items` rule without disabling it in the ruleset.
- Verification: Spectral lint → no errors (exit 0); 10 examples validated with `jsonschema` → 0 failures.
- Not checked: oasdiff (T3.3.5).
- Human review fields not filled.

## 2026-11-28 — Backend workspace skeleton (P03 T3.1.1)
- Agent: Claude Code (claude-sonnet-5-5). User: "do M3.1" (delivered task by task).
- Changed: new `backend/` (`Cargo.toml`, `Cargo.lock`, `rust-toolchain.toml`, `deny.toml`, `.gitignore`, `services/ticketing`, `crates/platform`, `crates/ticketing-catalog`, `crates/ticketing-inventory`); docs: phase 03, PROGRESS.
- Design: config read through a lookup function so tests never touch the process env; error messages fixed per code (no internals, threat model B3/B9); `/health` is liveness only, DB readiness comes with the schema; module crates not depended on until used (cargo warns on unused deps); no `license` field (repo has no LICENSE), private crates ignored by cargo-deny.
- Verification: cargo test 8 passed; clippy -D warnings clean; fmt check; cargo deny check ok; manual run with curl and SIGTERM.
- Not checked: Docker image (T3.1.2); CI (T3.3.1).
- Human review fields not filled.

## 2026-11-28 — Dockerfile and Compose base (P03 T3.1.2)
- Agent: Claude Code (claude-sonnet-5-5). User: "ok go".
- Changed: `backend/Dockerfile`, `backend/.dockerignore`, `backend/Cargo.toml` (tokio io-util, time), `crates/platform` (`health` module + tokio dep), `services/ticketing/src/main.rs` (`healthcheck` subcommand); new `infra/compose.yaml`, `infra/.env.example`; docs: phase 03, PROGRESS.
- Design: healthcheck = the service binary probing its own `/health` over loopback (no curl in distroless); `RUSTUP_TOOLCHAIN` set in the builder so rust-toolchain.toml does not download rustfmt/clippy; ports bound to 127.0.0.1; postgres password required (no default); postgres 18 volume at `/var/lib/postgresql`; ticketing has no DB wiring until T3.1.3.
- Verification: cargo test 11 passed, clippy, fmt, deny; compose config validated offline; probe tested against a fake server (200/503/closed) and the real binary.
- Not checked: docker build and compose up (no Docker access for the agent).
- Human review fields not filled.

## 2026-11-28 — Migration V1 and database roles (P03 T3.1.3)
- Agent: Claude Code (claude-sonnet-5-5). User: "do T3.1.3".
- Changed: new `backend/services/ticketing/migrations/0001_schema.sql`, `backend/services/ticketing/tests/schema.rs`, `infra/postgres/roles.sh`; `backend/Cargo.toml` + `Cargo.lock` (sqlx 0.9.1 without TLS, sha2 0.11.2; dev-dependencies of `ticketing` only), `infra/compose.yaml` (role passwords, init script mount), `infra/.env.example`; docs: phase 03, PROGRESS.
- Design: roles live outside migrations (cluster-wide, need passwords); immutability by grants (per table and per column) plus SECURITY DEFINER functions as the only write path for seats, categories and the current price version; a trigger rejects rows added to a published price version; extra `price_version` table so every version reference is a FK; UUIDv7 ids via PostgreSQL 18 `uuidv7()`; status columns as text + CHECK rather than enum types (easier to extend).
- Verification: 5 `#[sqlx::test]` tests against Compose PostgreSQL 18, all 16 workspace tests pass; clippy, fmt, cargo deny; migration applied as the non-superuser migrator (rolled back).
- Not checked: CI (T3.3.1); a Compose migrate step (T3.1.4).
- Human review fields not filled.

## 2026-11-28 — Seed, migrate step and file secrets (P03 T3.1.4)
- Agent: Claude Code (claude-sonnet-5-5). User: "okii" (start T3.1.4 with Compose secrets, as agreed).
- Changed: new `backend/crates/platform/src/db.rs`, `services/ticketing/src/seed.rs`, `src/bin/seed.rs`, `tests/seed.rs`; `services/ticketing/src/main.rs` (`migrate`), `src/lib.rs` (`MIGRATOR`), Cargo manifests (`default-run`, sqlx/serde_json deps), `backend/Dockerfile` (`BIN` arg), `infra/compose.yaml` (secrets, `migrate`, `seed`), `infra/postgres/roles.sh` (password files), `infra/.env.example`, root `.gitignore` (`/infra/secrets/`); docs: phase 03, PROGRESS.
- Design: seed is a second binary of the `ticketing` package (shares migrations, separate image, not a deployable); idempotency by fixed ids + skip-if-exists in one transaction rather than upserts, so a rerun never moves dates or reprices; prices only through `resolve_categories`; file secrets instead of env-sourced ones because Compose cannot inject the latter into `read_only` containers; the URL carries no password.
- Verification: 20 tests; clippy, fmt, deny; end-to-end on a throwaway Compose project (migrate, seed twice, `/health`, missing secret file).
- Not checked: CI (T3.3.1); seed time for the stadium (T3.1.5).
- Human review fields not filled.

## 2026-11-28 — Stadium seed dataset, large-layout query plans (P03 T3.1.5)
- Agent: Claude Code (claude-sonnet-5-5, then claude-opus-5-5). User: "do T3.1.5"; mid-task: "why won't we load it from some json file but in this source code???" → dataset moved to JSON; "continue the work, I think you can figure it out"; pointed out the 7-minute test was abnormal.
- Changed: new `backend/services/ticketing/seed/sky-arena.json`, `seed/stadium-40k.json`, `migrations/0002_large_layouts.sql`; rewritten `services/ticketing/src/seed.rs` (serde loader + inserts), `src/bin/seed.rs` (`SEED_DIR`), `tests/seed.rs`; `infra/compose.yaml` (seed dir mount); docs: phase 03, PROGRESS.
- Design: data in JSON, code only loads, validates and inserts; rules name categories (unique per pricing) instead of indexes; one file per venue, all files in the directory are seeded. Performance found by the stadium, not guessed: (1) correlated max-rank subquery → window; (2) `price_rule_match` made inlinable (dropping `SET search_path`, schema-qualified tables) so the planner stops nested-looping an opaque 1,000-row guess; (3) the real 7-minute cause, seen with EXPLAIN ANALYZE on unanalyzed tables: the seat FK check's generic plan chose the `(venue, layout, ord)` unique index and filtered on id, so `ANALYZE seat` after expansion. First attempt (1) alone was wrongly assumed sufficient; a test run hung and was killed, leaving a stale test database session that had to be terminated.
- Verification: 20 tests (~25 s); clippy, fmt, deny; fresh Compose project: seed twice (12.0 s, then 48 ms, no change), stadium count + checksum + 10 categories queried from the database.
- Not checked: CI (T3.3.1).
- Human review fields not filled.

## 2026-11-28 — Secrets removed from main's history (incident after #60)
- Agent: Claude Code (claude-opus-5-5). User: "do M3.2"; on the agent's question chose "Untrack + rewrite history".
- Found: local branch gone and files reverted after the merge of #60; the merged commit contained `infra/secrets/*`. Cause: the T3.1.5 branch was created from `1828fa9`, before #59 added `/infra/secrets/` to `.gitignore`; the files were not ignored there and a broad add picked them up. The agent's suggested `git add` list did not include them, but the agent did not warn that the branch predated the ignore rule.
- Done: `git rm --cached` + amend of the #60 commit (diff vs the old commit: only the three deletions); ruleset `protect-main` set to disabled, `git push --force-with-lease=main:9326462`, ruleset set back to active in the same command; rules verified unchanged; `origin/main` = `9338180`, no `infra/secrets` in its tree.
- Not done: rotation; purge of `refs/pull/60/head` (GitHub Support only).

## 2026-11-28 — Error envelope, request id, limits (P03 T3.2.1)
- Agent: Claude Code (claude-opus-5-5). User: "do M3.2" (one task per PR: T3.2.1 only).
- Changed: new `backend/crates/platform/src/http.rs`, `src/id.rs`; `error.rs` (3 codes), `lib.rs`, platform `Cargo.toml`, workspace `Cargo.toml` + `Cargo.lock` (`tower-http` 0.7.1, `uuid` 1.29.3); `services/ticketing/src/lib.rs` (router wrapped); `contracts/openapi.yaml` (code list); docs: phase 03, PROGRESS.
- Design: errors render in one outer middleware from a response extension, so every error path (including axum and tower-http rejections and panics) gets the same envelope and loses its original body; incoming request ids are echoed only when short and plain (log/header injection); timeout = 503 `TIMEOUT` (server-side limit, not the client's 408); limits are a `Limits` struct with defaults (env config not needed yet); SSE (P05) will need a route without the timeout.
- Verification: 32 tests; clippy, fmt, deny, Spectral; binary smoke run over HTTP.
- Not checked: CI (T3.3.1); request-id in log lines (T3.4.1).
- Human review fields not filled.

## 2026-11-28 — Events read API (P03 T3.2.2)
- Agent: Claude Code (claude-opus-5-5). User: "do T3.2.2".
- Changed: new `backend/crates/ticketing-catalog/src/events.rs`, `backend/services/ticketing/src/events.rs`, `services/ticketing/tests/events.rs`, `backend/.sqlx/` (2 queries); `ticketing-catalog` lib + manifest, `services/ticketing/src/lib.rs` (`router(pool)`, `/api/v1`), `src/main.rs` (lazy pool), `crates/platform/src/id.rs` (parsing), workspace `Cargo.toml` + `Cargo.lock` (sqlx `uuid` feature; dev: `jsonschema` without default features, `serde_norway`), `backend/Dockerfile` (`SQLX_OFFLINE`), `infra/compose.yaml` (ticketing DB env, secret, depends on migrate); docs: phase 03, PROGRESS.
- Design: catalog crate owns queries and the response shape, the service owns HTTP; keyset (not offset) pagination; times as text from SQL instead of a date-time dependency; raw query strings checked by hand so each bad field gets its own 400; contract validation in Rust tests (schema root = the contract's `components` + `$ref`), with a test that the validator rejects bad bodies; tests serve through a `SET ROLE ticketing_app` pool so missing grants would fail them.
- Verification: 40 tests; clippy offline, `sqlx prepare --check`, deny, fmt; Compose end to end over HTTP.
- Not checked: CI (T3.3.1: `cargo sqlx prepare --check` job still to add).
- Human review fields not filled.

## 2026-11-29 — Layout read API (P03 T3.2.3)
- Agent: Claude Code (claude-opus-5-5). User: "lam T3.2.3".
- Changed: new `backend/crates/ticketing-catalog/src/layouts.rs`, `backend/services/ticketing/src/layouts.rs`, `services/ticketing/tests/layouts.rs`, `services/ticketing/tests/common/mod.rs`, `backend/.sqlx/` (1 query); `ticketing-catalog` lib, `services/ticketing/src/lib.rs` (route), `crates/platform/src/id.rs` (`is_natural_id`), `tests/events.rs` (uses the shared helpers); docs: phase 03, PROGRESS, `docs/READING_LIST.md` (T3.2.2 reading list, user request).
- Design: serve `spec::text` straight from PostgreSQL (the column is the contract document; no parse/re-serialize, no Rust mirror of the Layout schema); fixture equality checked as JSON values (jsonb drops key order and whitespace); every stored layout is public (geometry only); canonical version spelling only, so an immutable URL is unique; error responses carry no `Cache-Control`; test helpers extracted once a second test file needed them.
- Verification: 46 tests; clippy offline, fmt, `sqlx prepare --check`, deny; throwaway Compose project over HTTP.
- Not checked: CI (T3.3.1).
- Human review fields not filled.

## 2026-11-29 — Pricing read API (P03 T3.2.4)
- Agent: Claude Code (claude-opus-5-5). User: "do T3.2.4".
- Changed: new `backend/crates/ticketing-catalog/src/pricing.rs` (query + RLE encoder), `backend/services/ticketing/src/pricing.rs`, `src/params.rs` (shared `eventId`/version checks, immutable cache constant), `tests/pricing.rs`, `backend/.sqlx/` (4 queries); `ticketing-catalog` lib, service `lib.rs` (route), `events.rs` and `layouts.rs` (use `params`), `tests/common/mod.rs` (`seeded`, `seeded_venue`), `tests/events.rs`; docs: phase 03, PROGRESS.
- Design: runs recomputed from the version's immutable rules so old version URLs never change; seat status kept out of an immutable body; unpublished versions 404 (still mutable); categories indexed by `position` order; the seat/match join done in Rust because the planner mis-estimates `price_rule_match` (found only at stadium size, in the Compose smoke run, not by the 249-seat tests) — a 40k test now guards it.
- Mistake caught: the first "BLOCKED seats are -1" test passed vacuously (seed blocks seats that rules still price); a `> 0` guard exposed it and the test now builds an unpriced blocked section.
- Verification: 55 tests; clippy offline, fmt, `sqlx prepare --check`, deny; throwaway Compose project over HTTP.
- Not checked: CI (T3.3.1); the stadium test was not re-run against the old single-join query (the smoke run showed that query timing out).
- Human review fields not filled.

## 2026-11-29 — Midterm peer insights (docs only)
- Agent: Claude Code (claude-opus-5-5). User: "gom insights cua doi thu vao docs/insights/".
- Changed: new `docs/insights/2026-11-29-midterm-peers.md` (8 peer repos: features, gaps, actions; `res/` polish audit).
- Method: shallow clones, README + code scan; peers not built or run.
- Human review fields not filled.

## 2026-11-29 — Account plan (docs only)
- Agent: Claude Code (claude-opus-5-5). User: "Tat nhien la ca 2 roi, hau het he thong deu ho tro ca 2 phuong thuc ma =], suy nghi len ke hoach giup tui nhe."
- Changed: `docs/ADR.md` (ADR 046 Proposed: accounts and sign-in), `docs/phases/02.md` (M2.27 demo account, 4 tasks), `docs/phases/04.md` (M4.0 linked to ADR 046; M4.1 split into draft groups M4.1a–d; Done-when extended), `docs/PROGRESS.md` (open decision).
- Design: identity proofing bought (OIDC provider, chosen in M4.0), session issued by `ticketing` (token exchange) so the gate and services verify one token format with no personal data and revocation lives in PostgreSQL; verified phone gates buying (named tickets were dropped, so it is the only cost of an extra account); explicit linking only; exam app gets a demo account behind the same `AccountSource` contract, with no sign-in form so "collects no data" stays true.
- Interpretation: "ca 2" read as both the demo account and real accounts, and "both methods" as more than one sign-in method (phone + Google); stated in chat.
- Not checked: provider facts (Firebase passkey support, data location, SMS terms) are from memory and flagged for M4.0.
- Human review fields not filled.

## 2026-11-29 — Green-on-dark palette survey (docs only)
- Agent: Claude Code (claude-opus-5-5). User: "khao sat cac phuong an thiet ke xoay quanh mau xanh la tren nen toi duoc ko".
- Changed: new `docs/insights/2026-11-29-green-palette-survey.md`, `docs/insights/2026-11-29-green-palettes.py` (variant definitions), `docs/insights/img/` (2 contact sheets). No app code changed: variants were applied to `colors.xml` in the `../yotsubastp-green` worktree one at a time and restored (`git status` clean afterwards); the phone was left on the `main` palette.
- Verification: 6 builds installed on CPH2127, same screens captured by script (Events, map fit, map zoomed with 2 selected seats) + grayscale; WCAG contrast computed from hex values.
- Design: D's first selected yellow failed the lightness check (1.18) and was lightened before capture; shared findings (accessible seat lightness, booked dot < 3:1, poster/tier colors dominate Events) recorded.
- Human review fields not filled.

## 2026-11-29 — T3.2.5 availability snapshot
- Agent: Claude Code (claude-opus-5-5). User: "tiep tuc task dang lam do di, nho tao PR".
- Changed: `backend/crates/ticketing-inventory/src/availability.rs` (status codes, bitmap encoder, snapshot query), `backend/services/ticketing/src/availability.rs` (handler, `max-age=1`), route in `src/lib.rs`, `tests/availability.rs` (decode = stored statuses, status changes, stadium size, 404/400, validator guard), `base64` dependency, 2 `.sqlx` files.
- Verification: `cargo test --locked` 66 passed; clippy, fmt, sqlx prepare check, cargo deny.
- Design: snapshot read in one statement (consistent without `seq`); a seat without `event_seat` row is a decode error (500), not AVAILABLE.
- Human review fields not filled.

## 2026-11-29 — T2.27.1 Demo account + Allowance (#70)
- Agent: Claude Code (claude-opus-5-5). User: "o @../yotsubastp-account/ la 1 task dang lam do, tiep tuc lam di, nho tao PR".
- Changed: `android/.../account/Account.kt` (`Account`, `AccountSource`, `DemoAccountSource`, `Allowance`), `AccountTest`; `UiState.seatsAllowed`, `SeatMapFragment.bindOwnedTickets` and checkout account line read `Allowance`.
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug` → 225 tests, 0 failures; lint clean.
- Design: `Allowance.remaining` delegates to `HoldRules.seatsAllowed`, so the map limit is unchanged (existing `StadiumViewModelTest` still passes); no visible UI change, so no device install.
- Human review fields not filled.

## 2026-11-29 — T2.27.2 Account screen
- Agent: Claude Code (claude-sonnet-5-5). User: "do T2.27.2, make sure to PR"; mid-task: work in a separate worktree (another session runs in the main checkout) → moved to `../yotsubastp-account`.
- Changed: `account/AccountOverview.kt` (events on sale, soonest first, with their `Allowance`) + `AccountOverviewTest`; `Route.Account` (+ encode/decode test); `ui/account/AccountFragment.kt`; `fragment_account.xml` (portrait, landscape two columns), `view_account_profile.xml`, `view_account_allowances.xml`, `item_account_allowance.xml`, `ic_avatar.xml`; avatar button in the Events header (both orientations); en + vi strings.
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug` → BUILD SUCCESSFUL, 226 tests, no new lint issue except `Overdraw` on the ripple row background; installed on CPH2127, screenshots of Events and Account in portrait and landscape (en).
- Design: avatar at the start of the header (next to My tickets it pushed that button under Yotsu); a row opens the event detail; display name stays account data (not translated).
- Human review fields not filled.

## 2026-11-29 — T3.4.1 JSON request logs and metrics (#71)
- Agent: Claude Code (claude-sonnet-5-5). User: "do T3.4.1, make sure to PR".
- Changed: `backend/crates/platform/src/{http,logging,metrics,config,lib}.rs`, `crates/platform/tests/logging.rs`, `services/ticketing/src/{lib,main}.rs`, `tests/common/mod.rs`, `prometheus-client` dependency, Dockerfile `EXPOSE 9090`, Compose `METRICS_ADDR` + localhost port, `.env.example`.
- Verification: `cargo test --locked` 70 passed; clippy, fmt, sqlx prepare check, cargo deny; `docker compose config`; binary smoke run.
- Design: `/metrics` on its own port (threat model B9: not on the public listener); route label = matched template; tower-http's panic layer logged the panic payload (found by the new test), replaced by a custom handler + JSON panic hook.
- Process: work started in the main checkout, which held another session's Android changes; moved to worktree `../yotsubastp-obs` before committing (Android files untouched).
- Human review fields not filled.


## 2026-11-29 — Cold start investigation + release R8 crash (agent)
- Request: cold start feels slow. Measured on device (debug ~3.0 s, release ~0.7 s warm) with `am start -W`, simpleperf and atrace; debug time is the debuggable runtime, app work is ~35 ms data + ~190 ms first frame.
- Found: release build crashed at launch (`IllegalAccessError`, R8 `packageScope` from the template). Fix: drop `packageScope` (branch `fix/release-r8-crash`, worktree `../yotsubastp-startup`).
- Verification: `assembleRelease testDebugUnitTest lintDebug lintRelease` pass (226 tests); release (debug-signed copy, id suffix `.perf`, measurement only) launches without crash.
- Human review fields not filled.

## 2026-11-29 — T2.27.3 Checkout and detail read the account
- Agent: Claude Code (claude-sonnet-5-5). User: "lam T2.27.3". Worktree `../yotsubastp-account-link`.
- Changed: `Allowance.afterBuying` + `AccountTest`; `CheckoutFragment.bindAccount` (masked phone from `DemoAccountSource`, title from `phoneVerified`, card opens Account); `EventDetailFragment.bindRules` (limit rule adds the account's count, opens Account); `item_detail_rule.xml` optional chevron, `fragment_checkout.xml` card id + ripple + chevron, `ic_chevron_right.xml`; `checkout_account_body` takes the phone as an argument (hard-coded "•••• 123" removed, en + vi), new `detail_rule_limit_yours`.
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug` → BUILD SUCCESSFUL, 227 tests, 0 failures, no new lint issue; device CPH2127: screenshots of the detail rule, checkout card (4/4), Account opened from both, hold still counting after back.
- Human review fields not filled.

## 2026-11-29 — T3.3.1 backend CI workflow (#74)
- Agent: Claude Code (claude-sonnet-5-5). User: "lam T3.3.1".
- Changed: `.github/workflows/backend.yml` (new).
- Verification: GitHub Actions run 46193109840 green (fmt, clippy, 70 tests on PostgreSQL 18 service container, sqlx prepare check). First run 46192861055 failed (macros compiled against the unmigrated DB); fixed in a second commit.
- Design: roles via the real `roles.sh` instead of inline SQL; one job (tests need the service container; fmt/clippy are fast to fail first).
- Human review fields not filled.

## 2026-11-29 — T2.27.4 Reset demo data
- Agent: Claude Code (claude-sonnet-5-5). User: "do T2.27.4". Worktree `../yotsubastp-account-reset`.
- Changed: `QueueStore.clear()`, `AlertMarks.clear()` (+ test fakes); `PrefsQueueStore`/`PrefsAlertMarks` take `SharedPreferences` (Context constructor kept); `BookingRepository.clear` + new `BookingStore` (`seed_removed` flag); `AccountFragment` reset button, confirm dialog, re-render; `EventsViewModel.refresh` called when the Events view is recreated; `MemoryPrefs` test fixture + `StoreResetTest` (one test per store); en + vi strings.
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug` → BUILD SUCCESSFUL, 230 tests, 0 failures, no new lint issue; device run as in the phase file, user's prefs restored afterwards (4 bookings back).
- Design: reset removes the demo seed ticket too (task: "My tickets empty"); in-memory holds/takeovers (`LiveInventory`) are not reset, a restart starts a fresh simulation anyway.
- Human review fields not filled.

## 2026-11-29 — T2.22.1 check + legend tap-through fix
- Agent: Claude Code (claude-sonnet-5-5). User: "do T2.22.1". Code was already on `main` (#23); only the human check was open. Worktree `../yotsubastp-legend`.
- Found on device: status rows no longer clickable, so their taps passed through the semi-transparent legend card to the map (zoomed in). Changed: `view_legend.xml` root `clickable="true"`, `focusable="false"`, `importantForAccessibility="no"`, `tools:ignore="KeyboardInaccessibleWidget"`.
- Verification: `./gradlew assembleDebug testDebugUnitTest lintDebug installDebug` → BUILD SUCCESSFUL, 227 tests, 0 failures, no lint issue on the legend (the first combined run failed without a message and passed on re-run); device screenshots before/after the fix.
- Human review fields not filled.

## 2026-11-29 — T2.22.6 re-check (no code change)
- Agent: Claude Code (claude-sonnet-5-5). User: "do T2.22.6". Code already merged (#27); ran the agent check again on the device.
- Verification: `dumpsys gfxinfo reset` around each gesture: idle 0, blocked drags 1 and 0, moving drag 22, "+" at max zoom 54 (likely ripple; unverified).
- Human review fields not filled.

## 2026-11-29 — T3.3.2 service images in CI (#77)
- Agent: Claude Code (claude-sonnet-5-5). User: "do T3.3.2".
- Changed: `.github/workflows/backend.yml` (`services` + `image` jobs).
- Verification: PR run 46194380362 green; image built, login/push skipped on the PR. Push to GHCR not verified yet (only happens on `main`).
- Design: publish gated on `check` and on `main`; tag by commit plus digest in the summary (consumers pin the digest); buildx provenance off so T3.3.3's attestation is the single one.
- Housekeeping: removed merged worktree `../yotsubastp-ci` and branch `ci/backend-workflow`.
- Human review fields not filled.
- Follow-up (same day): #77 merged; `main` run 46195915619 pushed `ghcr.io/sotsuba/ticketing@sha256:d17e83b9…84bc1`; T3.3.2 ticked (merged PR = done). T3.3.3 skipped at the user's request after the agent reported the private repo blocks code scanning and attestations.


## 2026-11-29 — T2.28.1 payment model (lane A)
- Agent: Claude Code (claude-sonnet-5-5). User: "Làm T2.28.1 (lane A của M2.28)".
- Changed (worktree `../yotsubastp-payment`, branch `feat/payment-model`): new `booking/PaymentMethods.kt`, `data/RecentPaymentStore.kt`, `PaymentMethodsTest`, `RecentPaymentStoreTest`; `PayMethod`/`CheckoutForm`/checkout UI untouched.
- Verification: `./gradlew :app:testDebugUnitTest :app:lintDebug` → 236 tests, 0 failures; lint pass.
- Design: no "Recently used" section without a known recent id (differs from the prototype, which defaulted to `qr`); empty groups dropped; labels stay in resources (T2.28.2).
- Human review fields not filled.

## 2026-11-29 — T2.28.3 checkout structure (M2.28 lane B)
- Agent: Claude Code (claude-sonnet-5-5). User: "Làm T2.28.3 (lane B của M2.28)".
- Changed (worktree `../yotsubastp-checkout`, branch `feat/checkout-layout`): `fragment_checkout.xml` rewritten (variant F), new `item_checkout_seat.xml`, `strings_checkout.xml` (en + vi), `colors_checkout.xml`, 4 drawables; `CheckoutFragment`; `CheckoutForm.agreed`, `FormError`, `PayStart.INVALID` and the account card removed; obsolete strings dropped.
- Verification: `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug` → 229 tests, 0 failures; lint 17 warnings, same as `main` (none in checkout files).
- Not done: agent screenshots (no device attached, no emulator).
- Human review fields not filled.

## 2026-11-29 — Similar backend repos (docs only)
- Agent: Claude Code (claude-opus-5-5). User: "tham khao cac github repo lam de tai tuong tu", then "okeeee" to saving the summary.
- Changed: new `docs/insights/2026-11-29-similar-backends.md` (12 repos: how each protects a seat, how many services, comparison with ADR 030/035/038; 6 more found, not studied).
- Method: `gh search repos`, READMEs and selected source through the GitHub API; nothing cloned, built or run.
- Human review fields not filled.

## 2026-11-29 — Android release workflow (T3.6.6)
- Agent: Claude Code (claude-opus-5-5). User: "tui nghi can 1 workflow release android apk"; chose signed + tag `android-v*.*.*` + APK only + version from tag/run number.
- Changed (branch `ci/android-release`): `.github/workflows/android-release.yml`, `android/app/build.gradle.kts` (version from Gradle properties); docs: ADR 048, PROGRESS, phase 03 T3.6.6.
- Checks: local simulation with a throwaway keystore: signing step script, `assembleRelease -PappVersionName=1.2.3 -PappVersionCode=42`, `apksigner verify` OK, `aapt2 dump badging` shows versionCode 42 / versionName 1.2.3. Workflow not run on GitHub yet (needs secrets + tag).
- Human review fields not filled.

## 2026-11-29 — Plan from Readest's CI (docs only)
- Agent: Claude Code (claude-opus-5-5). User: "tham khao cach readest lam ci app ay", then "len ke hoach de tan dung nhung y tuong ho da lam di".
- Read Readest workflows through the GitHub API (release, nightly, android-e2e, pr-gate, Android build.gradle.kts); nothing run.
- Changed: phase 03 T3.6.6 widened (attestation, mapping.txt, open semver versionCode), new T3.6.7 (emulator smoke of release APK), T3.6.4 (workflow_call from release-please); phase 12 M12.6 (Test Lab on tags, mapping to crash reporter, Play internal track pre-releases); READING_LIST entry.
- Not adopted: per-ABI APKs (no native code), self-updater `latest.json` (Play-only, ADR 020), OpenSSF Scorecard (repo is private), nightly cron (private-repo minutes), pr-gate via `pull_request_target` (ADR 043), upload retry script (re-run the job).
- Human review fields not filled.

## 2026-11-29 — ADR 048 amended (docs only)
- Agent: Claude Code (claude-opus-5-5). User: "a sua ADR di da" after the Readest plan.
- Changed: ADR 048 now records semver versionCode (replaces run number), `workflow_call` for release-please, secrets through `env:`, emulator smoke before upload, `mapping.txt` + attestation as release assets, and an unverified point (attestations in a private repo). Phase 03 T3.6.6 text follows.
- Human review fields not filled.

## 2026-11-29 — CI task review (docs only)
- Agent: Claude Code (claude-opus-5-5). User: "T3.3.3->6; consider lai xem con can k", then: repo goes public later (private now); gitleaks overkill.
- Changed: ADR 049; phase 03: T3.3.3 blocked until public, CodeQL split to T3.3.6 (blocked), T3.6.2/T3.6.4/T3.6.5 dropped. Evidence used: `gh run list` durations (Android 2–3 min, backend 6–12 min), #67/#68 history.
- Human review fields not filled.

## 2026-11-29 — T3.6.1 harden workflows
- Agent: Claude Code (claude-opus-5-5). User: "T3.3.3->6; consider lai xem con can k" → order agreed, "make sure to make PR".
- Changed (PR #82, `ci/harden-workflows`): `.github/workflows/android.yml`, `backend.yml` (SHA pins via `gh api`, `persist-credentials: false`, fixtures path filter, unsigned `assembleRelease`).
- Checks: YAML parses; CI on the PR (result in phase 03 / PROGRESS).
- Human review fields not filled.
- 2026-11-29: #82 merged by the user; T3.6.1 ticked, worktree and branch removed.

## 2026-11-29 — T3.6.3 Renovate
- Agent: Claude Code (claude-opus-5-5). User: "do T3.6.3".
- Changed (PR #83, `ci/renovate`): `.github/renovate.json5`.
- Checks: custom-manager regexes tested in Python against the repo (5 pins found); JSON5 parsed with node. `renovate-config-validator` via npx was denied by the auto-mode classifier; not run.
- Human review fields not filled.

## 2026-11-29 — T3.6.3 switched to Dependabot
- Agent: Claude Code (claude-opus-5-5). User: "why renovate", then "reject, vi ADR 043".
- Changed: PR #83 closed (branch and worktree removed); PR #84 (`ci/dependabot`): `.github/dependabot.yml`; ADR 050; phase 03 T3.6.3 rewritten; READING_LIST entry replaced.
- Checks: YAML parses. Not verified locally: GitHub's schema check (runs after merge).
- Human review fields not filled.

## 2026-11-29 — T3.6.7 emulator smoke test
- Agent: Claude Code (claude-opus-5-5). User: "do T3.6.7".
- Changed (PR #85, `ci/android-smoke`): `.github/workflows/android-smoke.yml`, `.github/scripts/android-smoke.sh`; label `e2e-android` created on the repo. Test PR #86 plants a crash.
- Checks: shellcheck + `bash -n` on the script, YAML parses; CI results recorded in phase 03.
- Human review fields not filled.

## 2026-11-29 — Dependabot PRs + T3.3.4 cargo-deny
- Agent: Claude Code (claude-opus-5-5). User: "checkout PR from dependency bots, if good, push", then "lam task tiep theo".
- Dependabot: #89 (org.json, test-only) merged after green CI; #88 (AGP, appcompat, material, constraintlayout, Gradle 9.9.2) green build, `@dependabot rebase` asked so the smoke workflow runs; #87 (base64 0.23) held: duplicates base64 next to sqlx's 0.22 and turns on new default `simd-unsafe` code for no gain.
- T3.3.4: PR #90 (`ci/cargo-deny`): `backend.yml` step, `deny.toml` comment, `dependabot.yml` comment. Local `cargo deny --locked check` all ok; planted LGPL crate rejected locally; CI results in phase 03.
- Human review fields not filled.
- 2026-11-29: #88 merged after build + smoke (run 46240462539) green; device look not checked.
- 2026-11-29: #90 CI hit a flaky platform test (asserts no "123" anywhere in metrics output; a duration sum contained it). Not caused by #90; job re-run. Fix proposed as a separate PR.

## 2026-11-29 — M2.29 seat map top bar and sheet redesign
- Agent: Claude Code (claude-opus-5-5). User: "chụp hình màn hình chọn seat … top bar và bottom sheet … đơn điệu và không thống nhất … consider lại mặt thiết kế", then "nah just do it" (skip the mock-up round).
- Review: device screenshots of the map, Events, event detail and My tickets; the earlier design canvases (sheet option A, green theme) read for context.
- Changed (worktree `../yotsubastp-mapchrome`, `feat/map-top-bar`, uncommitted): header pill (`view_map_top_bar`, `fragment_seat_map`), `MapChip` + `color/map_chip_background`, legend chip (`LegendBinder`), filled controls/legend (`bg_map_controls`, `bg_overlay_card`), top scrim; mini-pass ticket cards (`item_ticket_card`, `TicketCardAdapter`), opaque sheet, checkout-style total bar (`view_total_bar`); unused drawables, colors and strings removed.
- Checks: assembleDebug + 235 unit tests + lintDebug pass on `main` 8b886ba; agent screenshots on CPH2127 (pre-bump build): empty, 3 seats, 4 seats with accessible + 3,150,000 VND, legend open. Not checked: landscape, Vietnamese, the post-bump build on the device.
- Incident: a scripted retry loop sent 6 swipes to another app the user had opened on the phone (no taps); the capture of that screen was deleted. Device input now checks the foreground app first.
- Human review fields not filled.
- Follow-up (same day): user "pr di", "xong tu squash". Split into #92 (`feat/map-top-bar`: header, chips, legend, controls, opaque sheet surface) and #93 (`feat/map-sheet-tickets`: tickets, total bar); each branch built + 235 tests + lint on its own, the two merged locally equal the checked tree. CI `build` green on both. Both were already merged by the user's account before the agent's merge command ran; worktree and local branches removed.

## 2026-11-29 — Flaky test fix + T3.3.5 OpenAPI checks
- Agent: Claude Code (claude-opus-5-5). User: "okii, lalm task moi di" (taken as yes to the flaky-test fix and to ignoring base64 0.23).
- #87: commented `@dependabot ignore this minor version`. PR #94: `crates/platform/src/http.rs` test checks labels only; `cargo test -p platform` 27 pass, clippy clean.
- T3.3.5: PR #95 (`backend.yml` job `openapi`, `dependabot.yml` comment); planted break #96. Local Spectral (npx) clean, oasdiff no break vs #53, planted rename fails. Running the downloaded Spectral binary locally was denied by the auto-mode classifier; only its hash was checked.
- Human review fields not filled.
- 2026-11-29: #95 green (openapi 9s), planted break #96 failed as intended and closed; #94 green.
- 2026-11-29: #94 and #95 merged; T3.3.5 ticked; worktrees removed.
- Follow-up: user "làm nguyên nhóm công việc đó đi" (T2.22.7b–d in one pass). Built in `../yotsubastp-tray` (SheetTray model + 6 tests, removeAll/restore + 2 ViewModel tests, tray adapter, cross-fade, Undo snackbars, landscape row); targeted tests passed. On the device the user said "khoan revert ngay!, tôi không thích cái UI này cho bottom sheet": nothing had been committed; the worktree was reset and removed and the `main` build reinstalled.

## 2026-11-29 — T4.0.1 personal-data inventory
- Agent: Codex. Task: complete T4.0.1 in docs/phases/04.md.
- Added docs/PRIVACY.md: collection-to-deletion inventory, proposed purposes/bases and TTLs, consent/withdrawal, sensitive-data exclusions, processors/transfers, impact assessments, incident response, lake pseudonymization/deletion and Play disclosure mapping.
- Research: retrieved official Vietnam Law 91/2025/QH15 and Decree 356/2025/NĐ-CP sources, Ministry guidance, EUR-Lex GDPR and Google Play policy pages. Proposed engineering policy is distinguished from legal requirements and unimplemented controls.
- Updated phase checkbox and PROGRESS; provider selection and upcoming-booking deletion stay in T4.0.2. No real data collected or runtime behavior changed.
- Verification: checked local Markdown links and required topic coverage; documentation only, no build/runtime tests.
- Agent: Claude Code. Task: T4.0.2 in docs/phases/04.md.
- Research (web, 2026-11-29): Firebase privacy page (Auth US-only, 180-day backup deletion), Firebase pricing (phone SMS Blaze-only; Vietnam rate not readable), Auth0 phone-provider docs, Keycloak phone OTP status (no built-in; community plugin CI on KC 20/21), Keycloak token exchange docs, Vietnamese SMS brandname rules (Twilio, eSMS).
- User decisions: Keycloak self-hosted; block deletion while upcoming tickets exist; 14-day grace (proposed after the user's point about impulsive deletions).
- Added ADR 051; updated DOMAIN, ARCHITECTURE, API, PRIVACY, phase 04, PROGRESS. Docs only; no build/runtime tests. Real SMS delivery not tested (human check, T4.1c.2).
- Follow-up: user chose option B (ticketing owns linking) and deferring Google; ADR 051, DOMAIN, API, ARCHITECTURE, PRIVACY, phase 04 (T4.1b.1, T4.1c.1, T4.1c.2, new T4.1e.1) updated. Researched Keycloak JWT Authorization Grant docs (preview in 26.5; confidential clients only; pre-linked users; no replay check for Google).
- Second follow-up: user switched the PoC provider to Firebase Auth (phone only) with Keycloak as exit target, and chose GitHub Releases over Play for the pilot. Rewrote ADR 051, added ADR 052; updated DOMAIN, ARCHITECTURE, API, PRIVACY, phase 04 (T4.1b.0 Firebase setup, T4.1c.1/T4.1c.2, T4.5.2/T4.5.3).
- Third follow-up: read the exam PDF (mock data required; network/Firebase not forbidden; build failure caps 5/10; repo must be accessible). Researched Firebase SMS region policy and beforeSmsSent (Identity Platform; blocking an SMS undocumented). Updated phase 04 (T4.1a.2, T4.1b.0, T4.1b.1, T4.5.2) and added ADR 053 (laptop pilot host).

## 2026-11-29 — T4.1a.1 local sessions
- Agent: Codex. Branch: feat/local-session, worktree ../yotsubastp-session; no commit or push.
- Added migration 0003 for account, issuer-scoped account_identity and hashed-refresh session (app-role DML); local /dev/session reuses a synthetic account atomically under concurrent sign-in. New sessions have 256-bit random refresh tokens stored only as SHA-256 hashes and return credentials with Cache-Control: no-store.
- Added ES256 signing/verification via jsonwebtoken 12 RustCrypto, 15-minute minimal claims, public JWKS with a public-key thumbprint kid and AccessSession extractor. Production is default, requires a persistent external PKCS#8 P-256 key file and rejects dev identity and the bundled public test fixture by key material. Local Compose declares development explicitly; dev endpoint still defaults off.
- Extended platform error envelope with UNAUTHENTICATED/401, documented root endpoints and token schema in OpenAPI and environment setup in infra/.env.example. Extractor is signature-only; in-transaction liveness/revocation is explicitly T4.1a.2. Firebase and Android integration remain later tasks.
- Verification: cargo test --locked: 73 passed, 0 failed (3 new session tests; actual PostgreSQL and ticketing_app role); cargo clippy --workspace --all-targets --locked -- -D warnings; cargo fmt --check; cargo sqlx prepare --workspace --check; cargo deny check (advisories/bans/licenses/sources OK, duplicate-version warnings only). Scratch database codex_sessions_check only; existing app database not migrated.
- Contract checks: checksum-verified CI versions of Spectral 6.17.1 (no warn or higher) and oasdiff 1.41.0 (no breaking changes). Real binary: production startup rejects dev identity / fixture key; local HTTP health 200, JWKS 200/ES256, dev session 201/no-store. Tests initially exposed a test-router fallback merge error; corrected harness and reran successfully. No Android build/device test: backend-only task.

- 2026-11-29 follow-up (Codex): user requested commit and PR; created 82f883c (`feat(backend): add local session authentication`), pushed feat/local-session and opened https://github.com/sotsuba/yotsubastp/pull/97. No implementation changes or repeat tests in this follow-up.

## 2026-11-29 — T4.1a.2 refresh rotation and revocation
- Agent: Codex. User requested implementation and PR. Branch feat/session-rotation, worktree ../yotsubastp-rotation, based on merged #97.
- Migration 0004 keeps spent refresh hashes and successor hashes through the session lifetime and adds expiring auth-rate buckets. HMAC-SHA256 derives the same successor from the input refresh token and a secret derived from the signing PEM; plaintext refresh tokens never persist. Keep exact key bytes across restarts; revoke sessions before replacing the key. HMAC was already a transitive dependency; no new package versions.
- Added /api/v1/auth/refresh and /auth/signout (one/all); account-first/session-second locks, replay revocation committed before 401, database expiry after lock acquisition, and session::check for future booking transactions. Existing writes may complete before sign-out commits; writes started after it commits fail. JWT-only reads remain valid until access expiry.
- PostgreSQL one-minute limits: 60/IP across session endpoints; 30/account across refresh/sign-out; synthetic issuance 30/subject. Expired rate rows are reclaimed on requests. TCP ConnectInfo supplies IP; CF-Connecting-IP is accepted only from an explicitly configured, isolated tunnel peer and is ignored on direct requests. Documented trust configuration and retention in infra/.env.example; updated OpenAPI.
- Checks: cargo test --locked = 77 passed, 0 failed (real PostgreSQL via sqlx::test, service-role DML); clippy --workspace --all-targets --locked -- -D warnings; fmt --check; sqlx prepare --workspace --check; cargo deny check (duplicate warnings only). Spectral: no warn-or-higher findings; oasdiff: no breaking changes. All migrations applied to rotation_sqlx_check scratch only. Existing application DB unchanged.
- Real binary on loopback: health 200; synthetic session 201/no-store; simultaneous refresh 200 with identical successor; signout-all 204; revoked refresh 401. No tokens/headers logged by the smoke script. Tests cover fresh key loading, advanced successor retries, replay outside grace, blocked signout while a write transaction owns locks, protected HTTP writes after revocation, one vs all devices, unrelated accounts, expired/inactive sessions, per-account/IP 429, spoofed/direct and trusted tunnel headers, and window expiry.
- Initial failures: SQLx compile macros pointed at an unmigrated scratch DB (reran tests with checked-in offline metadata; online prepare ran against migrated scratch); response helper parsed empty 204 as JSON (fixed). Targeted and full suite then pass. No Android changes or device checks; next T4.1b.0.
- Delivery: committed d4b485e (`feat(backend): rotate and revoke sessions`), pushed feat/session-rotation, opened https://github.com/sotsuba/yotsubastp/pull/98. Scratch rotation_sqlx_check removed. Clean merged T4.1a.1 worktree/local branch removed after verifying #97 merged; remote branch untouched.

## 2026-11-29 — T4.2.1 booking write contract
- Agent: Codex. Branch: feat/booking-contract, worktree ../yotsubastp-booking-contract. User requested implementation and PR.
- Changed contracts/openapi.yaml only in Git: create hold, owner read, DELETE release and mock-confirm; local bearer auth, server price snapshots, DB-clock expiry, current phone checks, owner-only 404 and no-store.
- Defined success-only replay committed with the mutation, account/operation/key scope, canonical target/event+sorted-seat fingerprint, >=24 h retention, changed-payload conflict, bounded concurrent retry and post-retention reconciliation. POST replay checks current authorization but does not rerun sale/admission windows.
- Settled quota as active held + confirmed: confirm A then hold B at limit 1 returns LIMIT. Updated shared API/DOMAIN, phase status, PROGRESS and per-task READING_LIST; docs remain untracked by design.
- Verification: Spectral 6.17.1 no warning/error findings; oasdiff 1.41.0 no breaking changes against branch base; Python jsonschema validates 23 examples and resolves 137 local refs; git diff --check passes. No runtime/Android tests or device checks: API contract only; booking implementation starts T4.2.2.
- Follow-up: committed 76dd028, opened PR #99, merged origin/main to resolve session-contract conflicts in faf0944 (shared localSession scheme, both response sets preserved). Rechecked Spectral/oasdiff against updated main; 23 examples and 149 refs pass. PR #99 was merged by the time gh pr view ran; CI openapi SUCCESS, backend check still IN_PROGRESS at handoff. Marked task complete and removed the clean worktree/local branch; remote branch untouched.

## 2026-11-29 — T4.1a.2 merge and T4.1b.0 setup preparation
- Agent: Codex. User approved #98 and requested pulling then the next task. Verified #98 already merged; required check/openapi/services green, image build still running at inspection. Fast-forwarded clean main from a3f6fb1 to 467f79e. Removed clean merged rotation worktree/local branch; remote untouched.
- Claimed T4.1b.0, docs-only preparation in shared docs. No Firebase/GCloud executables or local credentials; discovered the official Firebase plugin through plugin-management, not installed, and suggested it. Requested project access and existing/new project selection asynchronously. No cloud changes, billing link, service-account/key generation or SMS request.
- Added docs/FIREBASE_SETUP.md with the actual package, keytool-read debug SHA-1/SHA-256, IAM delete-only permission, configuration steps and truthful pending evidence. Created ~/.local/share/yotsubastp/firebase-register.md outside the checkout, mode 0600, placeholders only and public debug certificate fingerprints. Release keystore.properties absent; did not generate or search for a private release key.
- Official-source review found a requirement mismatch: Android API key restrictions use SHA-1, not SHA-256; Firebase requires SHA-256 for Play Integrity and SHA-1 for reCAPTCHA. Sideload distribution can trigger reCAPTCHA, whose key requirements must be tested before choosing final restrictions. Recorded in PROGRESS/phase/setup; did not silently relax restrictions or declare provider setup complete.
- Verification: keytool public certificate inspection, package read from Gradle, register file permissions, local documentation links. No builds/tests run: no application code changed. T4.1b.0 stays open pending cloud access/configuration, release certificate and human delivery evidence.

## 2026-11-29 — T4.2.2 booking storage
- Agent: Codex. Branch feat/booking-schema; worktree ../yotsubastp-booking-schema; user requested next task/parallel PR workflow. Firebase T4.1b.0 remains in its own lane.
- Added migration 0005_booking.sql: reservation/items with immutable VND snapshots and total, original hold deadline, owner/expiry on event_seat, held+confirmed event/account quota, and actor/operation/key idempotency storage with a 32-byte fingerprint, paired success fields and >=24 h retention. Composite foreign keys prevent attaching a hold to another event or an unreserved item; indexes cover owner reads/expiry. SOLD retains its reservation link and clears inventory expiry.
- Grants permit app writes without DDL or snapshot/total rewrites. Final booking totals, expiry equality, event-specific limits, completed idempotency claims and state transitions remain the upcoming transaction handlers' responsibility. No booking endpoints or Firebase changes.
- Added 3 real-PostgreSQL schema tests: upgrade from seeded P03 migrations 1/2 as ticketing_owner, compare public bitmap and every published price version before/after/restart; app-role booking writes and forbidden rewrites/invalid FKs/states/quota; key uniqueness per actor+operation, success-only response shape, retention and cleanup grant. Updated availability fixture to create real synthetic ownership.
- Verification: targeted schema+availability 9 tests pass; full cargo test --locked 80 pass, 0 failures (includes final FK assertions); clippy workspace/all-targets --locked -D warnings; fmt --check; scratch migrate; sqlx prepare --workspace --check; cargo deny check all pass (duplicate-version warnings only). git diff --check passes. No runtime app database migration or device check. Logs: /tmp/booking-schema-*.log.
- Delivery: committed 8fa3c61 (`feat(backend): add booking storage schema`), pushed feat/booking-schema and opened https://github.com/sotsuba/yotsubastp/pull/100. Scratch database codex_booking_schema_check dropped after checks; clean worktree retained until review/merge.

## 2026-11-29 — T4.2.3 atomic hold
- Agent: Codex. User requested pull + next task/PR and clarified parallel lane is Firebase T4.1b.0. Confirmed #100 merged/CI check+openapi green, fast-forwarded clean main to 5fcd1a0 and removed clean booking-schema worktree/local branch. Claimed feat/atomic-hold in ../yotsubastp-hold.
- Added internal booking entry point: owns begin/commit/rollback, runs the merged session guard, checks current DB phone status. Inventory core accepts that transaction, holds event SHARE against pause/repricing, conditionally reserves held+confirmed quota, locks distinct seats in byte order with NOWAIT, and stores reservation/items/current server prices/DB expiry/seat versions atomically. Bounded lock_timeout also covers insertion of a contended first quota row.
- Added contract error codes/details helper to platform, reused workspace serde_json in inventory, and minimal admission migration 0006. Admission storage was pulled forward as a necessary prerequisite for T4.2.3 live HIGH_DEMAND checks; T4.2.7 keeps its complete handoff matrix and the gate API stays M12.4b. Admission row SHARE stabilizes a matching record while DB clock is rechecked after locks.
- Public POST routing is deferred to T4.2.4 so a publicly reachable mutation will have the promised durable retry semantics. Expired hold reclamation stays T4.3.1. No Firebase or Android changes, no device check, no running-app database mutation.
- Verification: targeted holds 3 pass; full cargo test --locked 83 passed / 0 failed. Tests use ticketing_app on real PostgreSQL: A+B occupied rollback (A unchanged and no quota charge), unknown/duplicate seats, server snapshots and 5-minute expiry, version increment, canonical output order, confirmed-seat quota, DB phone gate despite ver=true, normal hold after verification, missing/live admission, closed/paused/future sales, revocation and NOWAIT result before blocker unlock. Clippy first found a useless vec in a test helper; changed it to an array, reran the 3 tests and all-targets clippy -D warnings successfully. fmt, scratch migrate, SQLx prepare --workspace --check, cargo-deny all pass (duplicate-version warnings only).
- Delivery: committed dc481fe (`feat(backend): reserve seats atomically`), pushed feat/atomic-hold and opened https://github.com/sotsuba/yotsubastp/pull/101. Scratch codex_hold_check dropped after checks; clean worktree retained for review. Shared docs updated without tracking them. Next task is T4.2.4.

- 2026-11-29 (Codex, T4.1b.0): user requested placing ~/downloads/google-services.json. Parsed JSON, verified expected Android package and absence of service-account private_key/type; copied byte-for-byte to ../yotsubastp-firebase/android/app/google-services.json on feat/firebase-config under repository worktree rules. Download preserved. Private register updated from config identifiers. No Gradle/SDK changes, build, commit or cloud mutation; broader Firebase setup remains open.

## 2026-11-29 — T4.2.4 durable hold retries
- Agent: Codex. User requested pull + next task/PR. Verified #101 merged/all CI green, fast-forwarded clean main to d752d04, removed clean atomic-hold worktree/local branch and claimed feat/hold-idempotency in ../yotsubastp-idempotency. Firebase config remains in its parallel lane.
- Added create_keyed orchestration: canonical event UUID + sorted/validated seat IDs hashed with SHA-256, actor/operation/key claim, bounded one-second claim wait and stored success committed with the existing hold mutation. Replays recheck DB session/account/phone, preserve the original body/expiry and bypass current sale/admission windows. Successful keys retain 25 h (margin beyond >=24 h); cleanup batches at most 1000 expired rows using SKIP LOCKED and never mutates inventory.
- Exposed POST /api/v1/reservations with local bearer extraction, trusted-peer IP + account budgets, strict JSON/key validation, no-store for all reservation responses (including outer edge errors), and Retry-After for transient contention/rate limits. Added contract error codes; marked create implemented in OpenAPI.
- Three targeted real-PostgreSQL/router tests pass: simultaneous identical requests, discard response before reading then retry, actor scope/across sessions/canonical seat ordering, changed payload, failed claims rollback, authorization on replay, retention cleanup/reuse, bounded pending claim, 413 and per-account/IP 429.
- Full checks exposed two HTTP issues during development: applying no-store to all errors changed catalog expectations, so scoped cache policy outside the shared edge to reservation paths only; generic JSON rejection mapping swallowed body-limit 413, so preserved that status. Targeted idempotency tests pass after both fixes; final workspace checks and TCP smoke are running.

- 2026-11-29 (Codex, Firebase SDK setup slice): user supplied console Gradle setup. Added Google services plugin 4.6.0 and Firebase BoM/Auth aliases to the version catalog, applied root/app plugins, and added the Auth dependency; Analytics excluded per phone-only scope. Kept work on feat/firebase-config; no commit/push. Generated resources match downloaded app/project/key values, checked without printing those values. Merged manifest has INTERNET and FirebaseInitProvider, no AD_ID permission.
- Validation: console BoM 35.2.0/Auth 25.0.0 fails Kotlin compilation (metadata 2.4 vs compiler expectation 2.2). Verified official Google Maven mappings and Auth metadata; pinned BoM 34.19.0/Auth 24.2.0 (metadata 2.3) and reran assembleDebug testDebugUnitTest lintDebug under flock: BUILD SUCCESSFUL in 5m17s, 235 tests / 0 failures/errors/skips; lint 0 errors, 13 warnings. Initial baseline run happened before saved Gradle edits and is not counted as SDK validation. No tests added for dependency wiring.
- installDebug under flock: BUILD SUCCESSFUL in 10s; installed on 1 device (CPH2127). Foreground NotificationShade: no adb input, launch or screenshot. Asked user to open app and verify startup; phone sign-in is not yet wired or tested. Cloud console guidance: enable Phone, fictional test-number/fixed-code setup, save, and VN-only SMS region policy. Settings not verified through authenticated cloud tools. T4.1b.0/T4.1c.1 remain incomplete. Gradle daemon stopped at task end.
- Final workspace verification: cargo test --locked = 86 passed / 0 failed; all-targets workspace clippy -D warnings, fmt, scratch migration, SQLx prepare --workspace --check and cargo-deny pass (duplicate-version warnings only). Spectral has no warning/error findings, oasdiff reports no breaking changes, git diff --check passes. Live TCP smoke build is running.
- Live TCP/app-role smoke passed with the real ticketing binary and seeded scratch DB: concurrent identical 201 replies match; response body discarded after commit replays with its original expiry; changed payload returns 409; exactly two intended actions create two reservations/items/quota charges/keys. Server stopped after smoke; no Android/device test needed for this backend-only change.
- Delivery: committed ebddd53 (`feat(backend): replay idempotent hold requests`), pushed feat/hold-idempotency and opened https://github.com/sotsuba/yotsubastp/pull/102. Scratch database codex_idempotency_check dropped; clean worktree retained until review/merge. Shared docs remain untracked. Next T4.2.5.

## 2026-11-29 — T4.2.5 owner reservation lifecycle
- Agent: Codex. User requested pull + next task/PR. Verified #102 merged (backend/openapi/services green; image still running when inspected), fast-forwarded clean main to b44592e, removed clean idempotency worktree/local branch, claimed feat/reservation-transitions in ../yotsubastp-reservations. Firebase remains separate.
- Added inventory owner snapshot/read and release/confirm transitions, wired GET/DELETE /reservations/{id} and POST /reservations/{id}/confirm. Foreign owners get 404; every entry rechecks DB session/account, and confirm checks current phone status even on replay; read/release work without verified phone. Confirm body must be empty.
- Quota is locked before the reservation and byte-ordered NOWAIT seat locks. DB clock is read after lock acquisition; expired holds yield 410 and owner reads derive EXPIRED even before sweeper. Repeated RELEASED delete returns the original terminal snapshot without restoring quota again. Confirm retains original item prices, sets seats SOLD, clears inventory expiry and transfers held to confirmed without freeing purchase capacity. Snapshot/ownership mismatch rolls back.
- Factored existing key claim/store helpers for create and confirm; confirm hashes its reservation target, stores status 200/body in the same transaction, and replays across expiry. Unknown/released/already-confirmed-new-key states are checked; terminal CONFIRMED takes precedence over the original deadline. No new dependencies/migrations.
- Verification: three new real-PostgreSQL/router tests cover all foreign-owner operations, multi-seat release twice without phone, phone-required confirm, simultaneous confirm same key, reprice via service-role publication preserving held prices, confirmed quota at limit 1, state rejection, expiry/read/replay and key target conflict. An initial repricing fixture included a DRAFT NULL price version; filtered unpriced events, reran targeted tests successfully.
- Final cargo test --locked = 89 passed / 0 failed; clippy workspace/all-targets --locked -D warnings, fmt, scratch migrate, SQLx prepare --workspace --check, cargo-deny all pass (duplicate-version warnings only). Spectral clean; oasdiff no breaking changes; diff whitespace check passes. Real binary TCP/app-role smoke passes durable create retries, owner GET, repeated release, confirm/replay 200 with held price, foreign GET/DELETE/confirm 404 and final quota held=0/confirmed=1. No running-app database mutation, Android build or device test. Sweeper/reclaim remains T4.3.1; next T4.2.6.
- Delivery: committed 3fe1516 (`feat(backend): manage owned reservation transitions`), pushed feat/reservation-transitions and opened https://github.com/sotsuba/yotsubastp/pull/103. Scratch codex_reservations_check dropped after smoke; clean worktree retained for review. Shared docs remain untracked.

- 2026-11-29 Claude Code: T4.1b.0 scope moved to Spark + own test number (real SMS → new T4.1f.1); user confirmed cloud setup; committed feat/firebase-config as PR #104 (235 tests, lint pass).
- 2026-11-29 Claude Code: T4.1b.1a taken over from Codex; fixed compile/clippy, CDLA license exception; PR #105 (95 tests + live JWKS smoke).
- 2026-11-29 Claude Code: T4.1b.1b POST /auth/session, phone uniqueness, deny-by-default allowlist; PR #106 (102 tests, lock mutation check).
- 2026-11-29 Claude Code: T4.4.1 admin role + same-transaction audit (migration 0008, /admin/v1 roles + audit query); 100 backend tests, all backend checks pass; PR #107 (ce055ba).
- 2026-11-29 Claude Code: T4.2.6 PostgreSQL contention tests (tests/contention.rs, 4 tests, account-row starting gate); 99 backend tests, clippy/fmt/deny pass; PR #108 merged (f8cb223).
- 2026-11-29 Claude Code: T4.4.1 ticked (#107 merged); T4.4.2 split; T4.4.2a admin OpenAPI contract + CI lint for both contracts, PR #110.
- 2026-11-29 Claude Code: T4.1b.1c scoped to GET /me (link/unlink → T4.1e.1, user choice); PR #109 (115 tests).
- 2026-11-29 Claude Code: T4.5.1 cloudflared tunnel profile, ingress allow-list (/api/v1 only), fixed peer IP as TUNNEL_PEER_IP, runbook; PR #111 (compose config + cloudflared ingress validate/rule checks; tunnel itself not run).
- 2026-11-29 Claude Code: T4.3.1 hold expiry: inline reclaim in the hold tx, own-hold expiry before LIMIT, shared settle, batched in-process sweeper; 120 tests (+5 expiry, mutation-checked), all backend checks, real-binary worker smoke. PR #112 (b64293c), ticked before merge at the user's request.
- 2026-11-29 Claude Code: T4.3.2 Android hold client (OkHttp, per-action Idempotency-Key in SavedStateHandle, MockWebServer tests); 244 unit tests + lint pass; PR #113; UI wiring blocked on P03 server mode.
- 2026-11-29 Claude Code: T4.1b.2a (split from T4.1b.2) device list/revoke, DELETE /me (recent sign-in, blocked by SOLD seats until event.ends_at, holds released, all sessions revoked), POST /me/restore, sign-in during 14-day grace; migration 0010 event.ends_at (user decision; 0009 taken by #115); parent session fixed deletion vs sweeper race (EXPIRED overwritten as RELEASED). PR #116; erasure job + public page are T4.1b.2b.
- 2026-11-29 Claude Code: T4.1b.3 identity-provider boundary tests (src/boundary_tests.rs, 2 tests on the Firebase fixture: local session holds/releases/refreshes with the provider offline; exchange without a reachable signing key creates nothing); provider-cleanup analysis added to PRIVACY.md; PR #114
- 2026-11-29 Claude Code: T4.1b.1d pilot allowlist admin: versioned (ETag/If-Match) audited GET/PATCH /admin/v1/pilot-allowlist, migration 0009, real-exchange allow/deny + concurrent-writer tests; PR #115.
- 2026-11-29 Claude Code: C4 container diagram of the current state (main 9a2ea33) as assets/ARCHITECTURE.png (logos, no module detail); source docs/c4/c4.html, render.mjs; linked from PROJECT_CONTEXT.md. Docs only, no code.
