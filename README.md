<p align="center">
  <img src="patches-bundle.png" alt="Crunchyroll Evolved" width="128" height="128" />
</p>

# Crunchyroll Evolved — Morphe Patches

<p align="center">
  <strong>A complete, modular <a href="https://github.com/MorpheApp/morphe-patcher">Morphe</a> patch bundle bringing the Liquid Glass UI redesign, redesigned video player, custom playback speed &amp; gestures, Downloads tab, and UX polish to Crunchyroll Android.</strong>
</p>

<p align="center">
  <img alt="Target App" src="https://img.shields.io/badge/Crunchyroll-3.132.1-F47521?style=flat-square&logo=crunchyroll&logoColor=white" />
  <img alt="Morphe Patcher" src="https://img.shields.io/badge/Morphe%20Patcher-2.9.0-6E56CF?style=flat-square" />
  <img alt="Patches" src="https://img.shields.io/badge/Patches-13-00B894?style=flat-square" />
  <img alt="License" src="https://img.shields.io/badge/License-GPLv3-blue?style=flat-square" />
</p>

> **Patch By Awesome Vaibhav** · Feature requests &amp; feedback: [@blackdex](https://t.me/BlackDex)

---

## Feature Showcase Video

<p align="center">
  <a href="https://github.com/awesome-vaibhav-07/Crunchyroll-Evolved/releases/download/v1.3.1/crunchyroll_evolved.mp4">
    <img src=".github/assets/crunchyroll-evolved-preview.gif" alt="Crunchyroll Evolved Feature Showcase" width="720" />
  </a>
</p>

<p align="center">
  <a href="https://github.com/awesome-vaibhav-07/Crunchyroll-Evolved/releases/download/v1.3.1/crunchyroll_evolved.mp4">
    <strong>▶ Watch / Download Full Narrated HD Video (1:14, 1280×720 MP4 • 8.66 MB)</strong>
  </a>
</p>

---

## Add to Morphe Manager

<a href="https://morphe.software/add-source?github=awesome-vaibhav-07/Crunchyroll-Evolved">
  <img src=".github/assets/add-to-morphe.svg" alt="Add to Morphe" height="48">
</a>

Or manually add this URL in Morphe Manager under **Patch Sources**:

```text
https://github.com/awesome-vaibhav-07/Crunchyroll-Evolved
```

1. Open **Morphe Manager** and enable **Expert Mode** in Settings.
2. Add the repository URL above under **Patch Sources** (or import `crunchyroll-morphe-patches-1.0.0.mpp` locally).
3. Select a standalone **Crunchyroll `3.132.1`** APK (`com.crunchyroll.crunchyroid`).
4. Tap **Patch**, then install.

> [!NOTE]
> These patches modify **UI, layout, navigation, playback ergonomics, gestures, and local display preferences only**. They do **not** bypass subscriptions, DRM, authentication, or access controls.

---

## Supported App

| App | Package Name | Target Version | File Type | Form Factor |
| --- | --- | --- | --- | --- |
| **Crunchyroll** | `com.crunchyroll.crunchyroid` | **`3.132.1`** (verified) | `APK` | Mobile |

---

## Included Patches (13 — All Enabled by Default)

Full per-patch documentation is available in [PATCHES.md](PATCHES.md).

### Video Player
| Patch | Highlights |
| --- | --- |
| **Liquid Glass Player Controls & PiP** | 50% translucent obsidian bottom toolbar (portrait 8-col / landscape 3-section), right slide-in Netflix-style Settings & More Options panels, custom PiP button + receiver, screen lock pill, and fixed **Previous Episode** switching. |
| **Speed (0.25x-4x), Aspect Ratio & Gestures HUD** | Direct `0.25x`–`4.00x` speed slider & hold-and-swipe boost, 5 aspect ratio/crop modes (`Fit` / `Full` / `100%` / `Stretch` / `Custom Zoom + Pan`), center double-tap play/pause, subtitle drag zone, and vertical brightness (left) / volume (right) HUD. |
| **Subtitle Drag, Pinch Resize & Auto-Lift** | Long-press subtitles to drag Y offset and pinch-resize scale with separate portrait/landscape persistence and dynamic lifting above player controls. |
| **Skip Intro / Credits Translucent Glass** | 50% translucent frosted dark glass (`#8023252B` / `#80121620`) styling for Skip Intro / Credits / Recap / Preview buttons. |

### Liquid Glass UI
| Patch | Highlights |
| --- | --- |
| **Liquid Glass Core** | Core runtime bundling all 6 `LiquidGlass*` helpers + Compose extras for the Liquid Glass UI redesign. |
| **Watch Screen Portrait Glass Details** | Glowing episode header/actions card, `Content Advisory` warm-orange rim glow card, clean `Next Episode` header, and centered `All Episodes` pill. |
| **Show Page, Episodes, Season Picker & Music Glass** | Ambient bokeh poster backdrop with scroll blur, centered top-right overflow (`⋮`) glass circle, glowing episode items, season picker dialog, `ShowCta` pill, and Featured Music carousel. |
| **Account MOD Settings & Profile Glass** | Injects **MOD Settings** in both Compose `ProfileContent` and Fragment `SettingsListFragment` (`Liquid Glass Style` live switch, optional credits row, Download Location chooser: `Internal` / `SD Card` / `OTG`) plus Account/Settings glass styling. |
| **Continue Watching Glass Menus & Filter** | Dark glass (`#F0191A1D`) overflow menus with minimal vector icons, Remove/Mark-as-Watched persistence, empty header suppression, and automatic clear on replay. |
| **18dp Rounded Posters & Glass Edge Glow** | Two-pass frosted glass edge glow (`PosterGlowDrawer` + `clipPoster`) and consistent `18dp` rounded corners across Home, Continue Watching, Browse, Watchlist, Downloads, History, Manga, and Search cards (hero banners untouched). |

### Navigation
| Patch | Highlights |
| --- | --- |
| **Floating Liquid Glass NavBar & Search** | Floating translucent bottom navigation bar (View + Compose `MobileBottomNavigation`), top bar search/icon pills (`MainTopAppBar`), and Search toolbar with GPU `RenderEffect`/AGSL refraction (API 29+) and StackBlur fallback (API 26–28). |
| **Bottom Bar Downloads Tab** | Adds the **Downloads** tab between `Simulcasts` and `Account` with full route/switch wiring (`it0/t`, `it0/u`, `it0/u$a`, `it0/h3`, `it0/i3$a`, `au0/q$a`, `kn0/g0`) and the `l41/a` `isOffline` fragment argument crash fix. |

### Browse & Discovery
| Patch | Highlights |
| --- | --- |
| **Browse Default Sort: Newly Added** | Switches the default Browse/Category sort fallback from `Popularity` to `NewlyAdded` while keeping `Popularity` selectable in the sort picker. |

---

## Live Toggle Inside Crunchyroll

After patching and installing, open **Account → MOD Settings → Liquid Glass Style** to switch the Liquid Glass redesign on or off live without re-patching.

---

## Project Architecture

```text
crunchyroll-morphe-patches/
├── extensions/
│   ├── extension/                     # Java sources for all 6 LiquidGlass* helpers + compile-only stubs
│   └── proguard-rules.pro             # Keep rules & -dontwarn configuration
├── patches/
│   ├── src/main/kotlin/com/blackdex/crunchyroll/patches/
│   │   ├── shared/                    # Constants, removeBeforeExtend helper, LiquidGlassExtensionPatch
│   │   ├── player/                    # Player controls, speed/aspect/gestures, subtitles, skip button
│   │   ├── watchscreen/               # Portrait WatchScreenActivity glass details
│   │   ├── navigation/                # Floating nav bar + Compose bar + Downloads tab
│   │   ├── account/                   # Profile/Account MOD Settings & glass redesign
│   │   ├── showpage/                  # Show Page, episodes, season picker, ShowCta, Featured Music
│   │   ├── home/                      # Continue Watching dark glass menus & filtering
│   │   ├── browse/                    # Default Browse sort: Newly Added
│   │   └── ui/                        # 18dp rounded posters & frosted edge glow
│   └── src/main/resources/extensions/ # d8-compiled lg_helpers_dec20.mpe, compose_extras.mpe, and 11 disjoint ov_*.mpe packs
├── patches-list.json                  # Auto-generated patch manifest for Morphe Manager
├── patches-bundle.json                # Release bundle metadata
├── README.md                          # Repository overview
└── PATCHES.md                         # Detailed per-patch reference
```

### Why `remove-before-extend`?
Each patch removes its exact target classes in a pre-dependency step before Morphe merges its disjoint `.mpe` pack (`275` unique classes across `13` `.mpe` files, `0` duplicates). This guarantees clean replacement on both stock APKs and previously modded APKs, avoids `ClassMerger` stale-class mixing, and ships exact `d8` output without R8 outline bloat.

---

## Building from Source

### Requirements
- JDK 17+ (Temurin recommended)
- Android SDK Platform 35+ & Build Tools 34+
- Gradle wrapper (included)

### Build Command

```powershell
.\gradlew.bat :patches:buildAndroid :patches:generatePatchesList --no-daemon
```

Generated outputs:
- Patch bundle: `patches/build/libs/patches-1.0.0.mpp`
- Patch manifest: `patches-list.json`

---

## Publishing on GitHub

1. Create a new GitHub repository and push this project.
2. Create a release (e.g. `v1.0.0`) and attach:
   - `patches/build/libs/patches-1.0.0.mpp`
   - `patches-list.json`
3. Update `patches-bundle.json` with the release `download_url`, `version`, and `created_at` timestamp.

---

## Credits & License

- **Patch By Awesome Vaibhav** — [@blackdex on Telegram](https://t.me/BlackDex)
- Built with [Morphe Patcher](https://github.com/MorpheApp/morphe-patcher) (`2.9.0`) and `software.morphe.patches` (`2.3.1`)
- Licensed under [GPLv3](LICENSE)
