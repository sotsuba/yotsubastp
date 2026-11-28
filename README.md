<p align="center"><img src="assets/banners/readme-1600x400.png" alt="yotsubaSTP" width="100%"></p>

# Interactive Stadium Seating Map

Android app (Kotlin): pick concert seats on a stadium map drawn on one Canvas. Demo only: simulated data, no network, no real tickets.

Demo video: _TODO (link)_

## Build and run
Needs JDK 17+ (tested with 21) and the Android SDK (compileSdk 37, minSdk 24).
```bash
cd android
./gradlew assembleDebug          # APK: app/build/outputs/apk/debug/
./gradlew testDebugUnitTest      # JVM unit tests
./gradlew installDebug           # on a connected device
```

## Architecture
```
data.json ─▶ CatalogRepository ─▶ VenueLayoutBuilder ─▶ StadiumLayout (geometry, immutable)
                                 └▶ InventoryBuilder  ─▶ offers: seat → type, price, status
StadiumViewModel (StateFlow<UiState>, SavedStateHandle) ─▶ SeatMapFragment
   ├─ StadiumMapView (one Custom View: onDraw + touch) ─▶ MapRenderer, MapGestureController
   └─ legend, price filter, bottom sheet (XML Views + Material)
```
- `model/`, `layout/`, `viewport/`, `selection/`: pure Kotlin, no `android.*`, tested on the JVM.
- Four separate parts: geometry (`StadiumLayout`), inventory (`offers`), local selection/filter (`SeatSelection`, `FilterState`), viewport (`Viewport`). The Canvas only draws; taps go out as seat ids, the ViewModel decides.
- Single Activity + Fragments (map hub, Events, My tickets), FragmentManager back stack.

## Data
- `app/src/main/assets/data.json`: 1 venue (Sky Arena: 3 floor grids + 16 arc sections, 249 seats), 5 events, ticket categories and prices (VND).
- Layout is data: sections → zones and seats with world coordinates; `LayoutValidator` checks count, unique ids, no overlap.
- Per event: seats in a listing are available (type + price from the listing), the rest booked, a deterministic ~12% locked (hold in progress).

## Screen ↔ world
`Viewport(scale, offsetX, offsetY)`:
```
screen = world × scale + offset      world = (screen − offset) / scale
```
- Pan: offset += drag. Pinch: new scale (limited to fit…max), offset chosen so the world point under the fingers stays under them.
- Fit: largest scale showing the whole venue between the top bar and the collapsed sheet. Clamp keeps the map covering the visible area.
- Rotation keeps the world point at the visible center and the zoom relative to fit (`Viewport.restore`).

## Hit testing
Tap point → `screenToWorld` (inverse transform) → `HitTester.seatAt`: nearest seat within a tolerance of 12 dp converted to world units (`12dp / scale`), so taps work at any zoom. When seats are too small to tap, a tap on a section zooms into it (`SectionHitTester`).

## State
- `UiState` = layout + offers + selected ids + filter + purchase limit; derived: selected list, total, match count.
- Selection and filter live in `SavedStateHandle`: kept across rotation and process death. Reset and filter never change the selection.
- Map and bottom sheet read the same state, so selecting on the map and removing in the sheet stay in sync.
- The viewport is view state, saved by `StadiumMapView` itself.

## Performance
- `onDraw` allocates nothing: paths, rects, paints and labels are built once per layout; per-state paths are rebuilt only when the state changes (`Path.rewind()`).
- One View for all seats, no widget per seat.
- No redraw when a gesture changes nothing (edge or zoom limit). Measured with `dumpsys gfxinfo`: blocked drag 0 frames.

## AI usage
Built with Claude Code (Anthropic) as a coding agent: plans, code, tests and docs, one task at a time. Every change was built and tested; device behavior was checked on a phone. The student reviews and is responsible for all code.
