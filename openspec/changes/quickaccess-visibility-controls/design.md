## Context

The Quick Access HUD renders one button per visible feature in a draggable bar. Visibility is already modeled by two persisted string sets in `QuickAccessFeature` (`hiddenFeaturesConfig`, `shownFeaturesConfig`) with `quickAccessByDefault` metadata as the default; `QuickAccessHudView` reacts to both and reflows the grid. The per-feature chooser lives in `QuickAccessSettingsView` (Visible Features card), reachable today only by long-pressing the HUD gear or via the full `FeatureSettingDialog`'s Quick Access feature card. The HUD gear tap currently opens `FeatureSettingDialog`, which is the only in-game entry to the full settings dialog (the "Mindustry Tool" button exists only on the title screen menu).

Mobile players find the bar overcrowded and mis-tap-prone. The gaps are discoverability of the chooser, lack of bulk curation, and the full settings dialog depending on the gear tap this change repurposes.

## Goals / Non-Goals

**Goals:**

- One tap from the HUD gear to the Quick Access settings chooser.
- Bulk curation: Show all / Hide all / Reset to defaults, executing immediately.
- Preserve the in-game path to the full feature settings dialog via a pause-menu button that does not depend on any feature being enabled.
- Keep one shared visibility selection across platforms and orientations.

**Non-Goals:**

- No changes to Display Group settings (its popup and existing reset stay as-is).
- No mobile-specific or per-orientation default visibility.
- No confirmation dialogs or undo toasts for bulk actions — the three actions are each other's inverses.
- No new persistence keys; bulk actions write the existing `hidden`/`shown` sets.
- No changes to collapsible-badged behavior or to per-feature button long-press routing.

## Decisions

### Reuse the dual-override visibility model (no new state)

`QuickAccessFeature` gains three operations that write the existing config sets, computed from current values (copy-on-write, same as `setFeatureVisible` today):

- `showAllFeatures()` — `shown` = all candidate ids (all non-development features except Quick Access itself), `hidden` = empty.
- `hideAllFeatures()` — snapshot: `hidden` = ids of every *currently visible* feature, `shown` = empty. Alternative rejected: writing all ids into `hidden` permanently — that would suppress future default-on features shipped by updates, breaking the auto-appear behavior the `quickaccess-all-features` change established.
- `resetVisibility()` — both sets cleared, so visibility falls back to `quickAccessByDefault`.

The HUD reflows through the existing signal subscriptions; no structural rebuild, no new reactivity.

### Gear tap opens Quick Access settings; long-press removed

In `QuickAccessHudView.createItemButton`, the `__settings__` item's click opens `QuickAccessFeature.getSettingDialog()` (the cached `QuickAccessSettingsDialog`), replacing the `FeatureSettingDialog` it opens today; the `onLongClick` handler and the `settingDialog` field are deleted. The Quick Access settings view gains an "Open full settings" button that lazily creates and shows a `FeatureSettingDialog` (same caching pattern `Main` and the old HUD code use).

### Pause menu injection once per process

`Main` registers a `Vars.ui.paused.shown(...)` hook alongside `registerMindustryToolButton` on `ClientLoadEvent`, reusing the `PlayerConnectFeature.injectPauseMenuButton` pattern: guard by button element name, append a button row (mobile `buttonRow` vs desktop colspan handling), then swap cells into position. The button opens the shared lazy `FeatureSettingDialog` from `Main`. Process-lifetime registration per the project listener-ownership rules — no teardown, and settings access never depends on the Quick Access feature being enabled.

### Bulk buttons in the Visible Features card

`QuickAccessSettingsView` renders three immediate-action buttons (Show all, Hide all, Reset to defaults) in a `wrap()` row at the top of the Visible Features section, using `WebStyles` button styles and standard button sizing. All labels are new bundle keys with descriptive comments (`feature.quick-access.settings.show-all`, `hide-all`, `reset-defaults`, plus `feature.quick-access.settings.open-full-settings` and a pause-menu label key).

### Empty bar is handled by existing layout

After Hide all, `computeVisibleItems` yields only `__settings__`; the grid clamps columns to the item count and the bar shrinks to handle + gear. No special-casing, no auto-collapse.

## Risks / Trade-offs

- [Pause-menu layout crowding as multiple injected buttons accumulate] → guard by name, append below existing rows; the PlayerConnect pattern is already proven in production.
- [Muscle memory: users who long-pressed the gear lose that gesture] → tap now opens the dialog long-press used to; full settings stays one tap deeper plus the pause-menu entry.
- [Hide all leaves a nearly empty bar] → intentional; the gear remains as the recovery path into the chooser.
- [Show all overflows small screens] → user opted in; the grid wraps at `colsConfig` exactly as today.
- [Dialog `shown` hook leak] → registered exactly once per process from `ClientLoadEvent`; injection idempotent via named-element guard.

## Migration Plan

No persistence or schema changes; existing user `hidden`/`shown` values remain valid. Rollback is a plain revert.

## Open Questions

None — all decisions were settled during the design interview.
