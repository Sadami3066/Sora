# Brand assets

## Character

Sora's mark is a character in a light-blue hood whose opening forms a blue star above the head; the face is drawn with two dark oval eyes on a white tile. It appears at four sizes of detail:

| Where | Asset |
|---|---|
| App icon and avatars | the star preset, cut out on a white background |
| In-app brand mark | `PiBrandMark` renders the selected avatar preset in a squircle, so the mark follows the avatar the user picked |
| Fallback bitmap | `drawable-nodpi/pi_brand_bot_light.webp` and `pi_brand_bot_dark.webp` |
| Wordmark | `DdWordmark` in the `design` module draws `Sora.` with the current theme's ink and accent colors |

The character is a portrait, not a mascot pose set: there is no separate waving or reacting artwork to keep in sync.

## App icon

The Android adaptive icon lives in `apps/android/app/src/main/res/`:

| File | Purpose |
|---|---|
| `mipmap-anydpi-v26/ic_launcher.xml` | Default adaptive icon: background color, foreground, monochrome layer |
| `drawable-nodpi/ic_launcher_foreground.png` | Default foreground, drawn inside the adaptive-icon safe zone |
| `drawable-nodpi/ic_launcher_monochrome.png` | Monochrome layer for themed icons on Android 13+ |
| `drawable-nodpi/ic_notification.png` | White silhouette for notification small icons |
| `values/colors.xml`, `values-night/colors.xml` | `pi_icon_background` (`#FFFFFF`) |

Users can change the icon, so the default is one of sixteen presets. Each preset is a pair of files:

- `mipmap-anydpi-v26/ic_launcher_<preset>.xml` — the adaptive icon definition;
- `drawable-nodpi/ic_launcher_fg_<preset>.webp` — its foreground.

The presets are `star`, `star2`, `cloud`, `cute`, `terminal`, `bird`, `balloon`, `evil`, `leaf`, `lunar`, `solar`, `aurora`, `lightning`, `meteor`, `rainbow`, and `snow`; `star` is the default. Each preset is exposed through its own `activity-alias` in `AndroidManifest.xml`, which is how Android switches the launcher icon without reinstalling. Adding a preset means adding the drawable, the adaptive-icon XML, and the alias together.

The launcher background is white in both light and dark launchers, so the foreground stays legible; replace the foreground and monochrome layer together when the mark changes.

## Desktop icons

`apps/desktop/assets/icons/` holds what the Electron shell needs:

| File | Purpose |
|---|---|
| `icon.png`, `icon.icns`, `icon.ico` | Packaged application icon per platform |
| `32x32.png`, `128x128.png`, `128x128@2x.png` | Linux window and taskbar sizes |
| `Square*Logo.png`, `StoreLogo.png` | Windows package assets |
| `tray.png` | Default tray icon |
| `presets/<preset>.png`, `presets/<preset>-tray.png` | Runtime window and tray icons for each of the sixteen presets |

At runtime the shell resolves the icon from the user's preset (`presets/01-star.png` and `presets/01-star-tray.png` by default) and falls back to `icon.png`, `tray.png`, then `32x32.png`. On macOS the same image is applied to the dock.

## Bot avatars

Avatars are per Bot and user-editable:

- The sixteen presets above are offered as avatars; the default is `01-star`.
- An uploaded avatar replaces the preset and is stored under `~/.sora/bot-avatars`.
- `apps/web/src/lib/botAvatarPresets.ts` is the single list of preset ids, labels, and the legacy id remap; Android mirrors it in `BotAvatarPresets.kt`.

## Fonts

| Font | File | License |
|---|---|---|
| Fredoka (default) | `design/src/main/res/font/fredoka_variable.ttf` | SIL Open Font License 1.1 |
| Open Runde | `design/src/main/res/font/open_runde_regular.otf`, `open_runde_medium.otf`, `open_runde_semibold.otf` | SIL Open Font License 1.1 |
| Lora | `design/src/main/res/font/lora_variable.ttf` | SIL Open Font License 1.1 |
| Manrope | `design/src/main/res/font/manrope_variable.ttf` | SIL Open Font License 1.1 |

Font licenses are packaged from `design/src/main/assets/licenses/`. Chinese text uses the system font; no CJK font is bundled.

License texts live in `design/src/main/assets/licenses/` (`fredoka-OFL.txt`, `open-runde-OFL.txt`, `lora-OFL.txt`, `manrope-OFL.txt`) and are packaged in the APK.

## Icons

- UI icons come from the [Milo Modern icon set](../milo-modern-icons-200-revised/README.md) (regular weight), with the catalog in `design/icons/`.
- A few glyphs without a Milo equivalent are hand-drawn vectors based on [Tabler Icons](https://github.com/tabler/tabler-icons) v3.50.0 (MIT); the license text is packaged from `design/src/main/assets/licenses/tabler-MIT.txt`.
- Provider and vendor logos live in `assets/pi-provider-logos/` and `assets/vendor-logos/`; see their README files for sources and licenses.
