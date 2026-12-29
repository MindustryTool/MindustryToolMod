## 1. Visibility operations

- [x] 1.1 Add `showAllFeatures()`, `hideAllFeatures()` (snapshot: currently visible ids into `hidden`, `shown` cleared), and `resetVisibility()` (both sets cleared) to `QuickAccessFeature`, writing the existing `hiddenFeaturesConfig`/`shownFeaturesConfig` sets copy-on-write
- [x] 1.2 Extend `QuickAccessVisibilityTest` with state-transition tests: show-all makes all candidates visible, hide-all leaves none visible with snapshot ids in `hidden`, a default-on feature registered after hide-all still appears, reset restores metadata defaults without touching order

## 2. Quick Access settings UI

- [x] 2.1 Reroute the HUD settings gear in `QuickAccessHudView`: tap opens `QuickAccessFeature.getSettingDialog()`; remove the gear's `onLongClick` handler and the `FeatureSettingDialog` field
- [x] 2.2 Add Show all / Hide all / Reset to defaults immediate-action buttons in a `wrap()` row at the top of the Visible Features card in `QuickAccessSettingsView`, wired to the new operations
- [x] 2.3 Add an open-full-settings button in the Quick Access settings view that lazily creates and shows a `FeatureSettingDialog`
- [x] 2.4 Add bundle keys with descriptive comments to `assets/bundles/bundle.properties`: `feature.quick-access.settings.show-all`, `feature.quick-access.settings.hide-all`, `feature.quick-access.settings.reset-defaults`, `feature.quick-access.settings.open-full-settings`

## 3. Pause menu entry

- [x] 3.1 Add a `registerPauseMenuButton()` registration in `Main` on `ClientLoadEvent`: a `Vars.ui.paused.shown(...)` hook that injects a Mindustry Tool button (mobile `buttonRow` / desktop colspan handling, named-element idempotency guard, cell swap placement) following the `PlayerConnectFeature` pattern, opening the shared lazy `FeatureSettingDialog`
- [x] 3.2 Add the pause menu button label bundle key with a descriptive comment to `assets/bundles/bundle.properties`

## 4. Verification

- [x] 4.1 Run the mod module test suite and `checkBundles` (all new keys must pass bundle verification)
- [x] 4.2 Verify the AGENTS.md completion checklist: no hardcoded user-visible strings, no Java 9+ runtime APIs, no raw types or unnecessary casts, feature-oriented structure preserved
