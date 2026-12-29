## Why

Mobile players report the Quick Access HUD bar is overcrowded and causes mis-taps (e.g. a player who only needs Free Camera and Army Control still sees every default-on feature). Per-feature visibility already exists in Quick Access settings, but the entry point (long-pressing the HUD gear) is undiscoverable, curating the bar means unchecking every feature one by one, and the full Mindustry Tool settings dialog is reachable in-game only through the HUD gear — a button this change repurposes.

## What Changes

- **HUD gear repurposed**: tapping the settings gear on the Quick Access HUD opens Quick Access settings directly (where the Visible Features chooser lives); the gear's long-press shortcut is removed.
- **Path to full settings restored**: the Quick Access settings dialog gains a button that opens the full Mindustry Tool feature settings dialog (`FeatureSettingDialog`).
- **Pause menu entry**: a Mindustry Tool button is injected into Mindustry's in-game pause menu (`Vars.ui.paused`) opening the full feature settings dialog, on both mobile and desktop, following the established `PlayerConnectFeature` injection pattern. It is registered once per process from `Main` (like the main-menu button) and does not depend on the Quick Access feature being enabled.
- **Bulk visibility actions**: the Visible Features section in Quick Access settings gains three immediate-action buttons:
  - **Show all** — every candidate feature id written to `shown`, `hidden` cleared.
  - **Hide all** — snapshot semantics: every currently visible feature id written to `hidden`, `shown` cleared. Future default-on features from mod updates still auto-appear.
  - **Reset to defaults** — both `hidden` and `shown` cleared, falling visibility back to `quickAccessByDefault` metadata. Order, columns, opacity and position are untouched.
- **Empty bar behavior**: after Hide all the bar degrades to the drag handle plus the settings gear; no auto-collapse, and the gear still reaches the chooser to re-enable features.
- No new persistence: bulk actions write the existing `hidden`/`shown` config sets. Defaults stay metadata-driven and identical across mobile/desktop and orientations.

## Capabilities

### New Capabilities
- `pause-menu-settings`: In-game pause menu button that opens the full Mindustry Tool feature settings dialog, injected into `Vars.ui.paused` once per process, mobile and desktop.

### Modified Capabilities
- `quickaccess-visibility`: Adds bulk visibility actions (Show all / Hide all / Reset to defaults) with snapshot hide semantics and empty-bar behavior, and redefines the HUD settings gear entry point (tap opens Quick Access settings; long-press removed; in-dialog button opens the full settings dialog).
- `web-features`: `FeatureSettingDialog` entry points change from main menu + HUD gear tap to main menu + pause menu + Quick Access settings in-dialog button.

## Impact

- `mod/src/mindustrytool/features/quickaccess/QuickAccessHudView.java` — gear click/long-press routing.
- `mod/src/mindustrytool/features/quickaccess/QuickAccessSettingsView.java` — bulk action buttons, open-full-settings button.
- `mod/src/mindustrytool/features/quickaccess/QuickAccessFeature.java` — show-all/hide-all/reset visibility operations.
- `mod/src/mindustrytool/Main.java` — pause menu button registration.
- `assets/bundles/bundle.properties` — new keys (show-all, hide-all, reset-defaults, open full settings, pause menu button label) with descriptive comments.
- `mod/src/test/java/mindustrytool/features/quickaccess/QuickAccessVisibilityTest.java` — state-transition tests for bulk actions.
