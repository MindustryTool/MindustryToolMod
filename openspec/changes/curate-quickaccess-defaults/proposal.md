## Why

A fresh install currently ships 15 default-on Quick Access HUD features (plus the settings gear) — roughly three rows of buttons — which is exactly the overcrowding and mis-tap problem mobile players report. The default set should be a curated list of important features so the bar ships as a single tidy row.

## What Changes

- Curate the default Quick Access HUD set to exactly five features: **quick-schematic-grid, smart-upgrade, display-group, god-mode, time-control** (via `quickAccessByDefault` metadata).
- Flip the ten features leaving the default bar to `quickAccessByDefault(false)`: army-control, translation, autoplay, pretty-chat, quick-rotate, callout, smart-drill, map-rules, chat, free-camera.
- No new mechanism: defaults keep flowing from `quickAccessByDefault` metadata. display-group stays default-on as the sole HUD gateway to the eight display overlay features.
- Every removed feature stays reachable: one checkbox in Quick Access settings, Show all, the pause-menu Mindustry Tool button, and existing keybinds where present.
- No migration: users with existing `hidden`/`shown` overrides keep their explicit choices; only untouched installs observe the new curated defaults.

## Capabilities

### New Capabilities

(none)

### Modified Capabilities
- `quickaccess-visibility`: adds a requirement pinning the curated default-on set and the rule that future features ship default-off unless their metadata opts in.
- `free-camera`: metadata requirement changes `quickAccessByDefault(true)` to `quickAccessByDefault(false)`; the "present on HUD by default" scenario becomes hidden-by-default until pinned.
- `map-rules`: registration requirement changes `quickAccess(true)` to `quickAccess(false)`; the QuickAccess presence scenario becomes hidden-by-default until pinned.

## Impact

- Ten metadata builder lines: `ArmyControlFeature`, `TranslationFeature`, `AutoplayFeature`, `PrettyChatFeature`, `QuickRotateFeature`, `CalloutFeature`, `SmartDrillFeature`, `MapRulesFeature`, `ChatFeature` (`.quickAccess(true)` → `.quickAccess(false)`) and `FreeCameraFeature` (`.quickAccessByDefault(true)` → `.quickAccessByDefault(false)`).
- Spec deltas for `quickaccess-visibility`, `free-camera`, `map-rules`.
- No persistence, UI code, or bundle changes.
- Test suite re-run to confirm nothing asserts the old default-on list.
