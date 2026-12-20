# Patches Reference

Generated summary for **Crunchyroll Liquid Glass Morphe Patches** `v1.0.0`.

- **Package:** `com.crunchyroll.crunchyroid`
- **Target Version:** `3.132.1` (APK, Mobile)
- **Bundle File:** `patches/build/libs/patches-1.0.0.mpp`
- **Author:** Patch By Awesome Vaibhav ([@blackdex](https://t.me/BlackDex))

---

## Liquid Glass UI

### `Liquid Glass Core`
- **Default:** `ON`
- **Extensions:** `lg_helpers_dec20.mpe`, `compose_extras.mpe`
- **Description:** Core Liquid Glass UI runtime for Player, Navigation Bar, Account, Show Page, Watch Screen, and Continue Watching.

### `Watch Screen Portrait Glass Details`
- **Default:** `ON`
- **Depends on:** `Liquid Glass Core & Mod Credits`, `Liquid Glass Player Controls & PiP`
- **Description:** Liquid Glass styling on portrait `WatchScreenActivity`: glowing episode header/actions card, `Content Advisory` warm-orange rim glow card, clean `Next Episode` section header, and centered `All Episodes` pill.

### `Show Page, Episodes, Season Picker & Music Glass`
- **Default:** `ON`
- **Extension:** `ov_show_page.mpe` (`5` classes)
- **Description:** Ambient bokeh poster backdrop with scroll blur, centered top-right overflow (`⋮`) glass circle, glowing episode items, season picker dialog, `ShowCta` pill, and Featured Music carousel.

### `Account MOD Settings & Profile Glass`
- **Default:** `ON`
- **Extension:** `ov_profile_mod.mpe` (`4` classes)
- **Description:** Injects **MOD Settings** in both Compose `ProfileContent` (`vt0/d1`, `vt0/i1`) and Fragment `SettingsListFragment` (`ew0/a0`) with live `Liquid Glass Style` switch, optional credits row, Download Location chooser (`Internal` / `SD Card` / `OTG`), and atmospheric Account/Settings styling.

### `Continue Watching Glass Menus & Filter`
- **Default:** `ON`
- **Extension:** `ov_continue_watching.mpe` (`5` classes)
- **Description:** Dark glass (`#F0191A1D`) overflow menus with minimal vector icons, persistent Remove/Mark-as-Watched filtering, empty header suppression, and replay dismissal clearing.

### `18dp Rounded Posters & Glass Edge Glow`
- **Default:** `ON`
- **Extension:** `ov_posters.mpe` (`18` classes)
- **Description:** Adds `clipPoster` + two-pass frosted glass edge glow (`PosterGlowDrawer`) and standardizes `18dp` rounded corners across Home, Continue Watching, Browse, Watchlist, Downloads, History, Manga, and Search cards while keeping hero banners untouched.

---

## Video Player

### `Liquid Glass Player Controls & PiP`
- **Default:** `ON`
- **Extension:** `ov_player_controls.mpe` (`3` classes)
- **Description:** 50% translucent obsidian bottom toolbar (portrait 8-column / landscape 3-section), Netflix-style Settings & More Options slide-in panels, custom PiP button + `BroadcastReceiver`, screen lock pill, and fixed **Previous Episode** switching.

### `Speed (0.25x-4x), Aspect Ratio & Gestures HUD`
- **Default:** `ON`
- **Extension:** `ov_speed_gestures.mpe` (`5` classes)
- **Depends on:** `Liquid Glass Player Controls & PiP`
- **Description:** Direct `0.25x`–`4.00x` speed bar overlay & hold-and-swipe speed boost, 5 aspect ratio/crop modes (`Fit`, `Full`, `100%`, `Stretch`, `Custom Zoom + Pan`), center double-tap play/pause, subtitle adjustment zone, and vertical brightness (left) / volume (right) swipe HUD.

### `Subtitle Drag, Pinch Resize & Auto-Lift`
- **Default:** `ON`
- **Extension:** `ov_subtitles.mpe` (`1` class)
- **Depends on:** `Liquid Glass Player Controls & PiP`
- **Description:** Long-press subtitles to drag Y offset and pinch-resize scale with separate portrait/landscape SharedPreferences and dynamic lifting above player controls.

### `Skip Intro / Credits Translucent Glass`
- **Default:** `ON`
- **Extension:** `ov_skip_button.mpe` (`1` class)
- **Description:** Updates Skip Intro / Credits / Recap / Preview buttons to 50% translucent frosted dark glass (`#8023252B` / `#80121620`).

---

## Navigation

### `Floating Liquid Glass NavBar & Search`
- **Default:** `ON`
- **Extension:** `ov_floating_navbar.mpe` (`7` classes)
- **Description:** Floating translucent bottom navigation bar (View + Compose `MobileBottomNavigation` including `it0/d0$a`), top bar icon/search pills (`MainTopAppBar`), and Search toolbar using GPU `RenderEffect`/AGSL refraction (API 29+) with StackBlur fallback (API 26–28).

### `Bottom Bar Downloads Tab`
- **Default:** `ON`
- **Extension:** `ov_downloads_tab.mpe` (`8` classes)
- **Depends on:** `Floating Liquid Glass NavBar & Search`
- **Description:** Inserts the **Downloads** tab between `Simulcasts` and `Account` with full enum/switch/host wiring (`it0/t`, `it0/u`, `it0/u$a`, `it0/h3`, `it0/i3$a`, `au0/q$a`, `kn0/g0`) and the `l41/a` `isOffline = Boolean.FALSE` fragment argument crash fix.

---

## Browse & Discovery

### `Browse Default Sort: Newly Added`
- **Default:** `ON`
- **Extension:** `ov_browse_sort.mpe` (`18` classes)
- **Description:** Switches default Browse/Category sort fallback from `Popularity` to `NewlyAdded` while keeping `Popularity` selectable in the sort picker.

---

## Features (`v1.0.0`)
- Liquid Glass floating bottom navigation bar, top search/icon pills, and live **MOD Settings → Liquid Glass Style** toggle.
- Redesigned translucent video player with Netflix-style Settings & More Options panels, custom PiP, screen lock, and Previous/Next Episode controls.
- Custom playback speed (`0.25x`–`4.00x`) with hold-and-swipe boost, 5 aspect ratio/crop modes with zoom & pan, center double-tap play/pause, and brightness/volume swipe HUD.
- Long-press subtitle drag & pinch resize with separate portrait/landscape memory and auto-lift above player controls.
- Translucent Skip Intro / Credits / Recap / Preview buttons.
- Portrait Watch Screen glass cards (`Content Advisory`, episode header, clean `Next Episode` header, `All Episodes` pill).
- Show Page ambient bokeh backdrop with scroll blur, centered overflow glass circle, glowing episode list, season picker, and Featured Music carousel.
- Bottom bar **Downloads** tab between Simulcasts and Account.
- Dark glass Continue Watching overflow menus with Remove/Mark-as-Watched filtering.
- Default Browse sort set to **Newly Added**.
- `18dp` rounded posters with subtle frosted glass edge glow.
