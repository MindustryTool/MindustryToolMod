# quickaccess-visibility Specification

## Purpose

Feature visibility model for the Quick Access HUD based on dual overrides (`hidden` and `shown` string sets), metadata default visibility (`quickAccessByDefault`), and HUD button long-press fallback to `getMainDialog()`. Created by archiving change quickaccess-all-features. Extended with HUD settings-gear entry routing, bulk visibility actions, and the Quick Access settings bulk controls by archiving change quickaccess-visibility-controls. Extended with the curated default Quick Access HUD set by archiving change curate-quickaccess-defaults.
## Requirements

**Source: quickaccess-all-features**

### Requirement: Feature metadata default QuickAccess visibility

The system SHALL support declaring default QuickAccess HUD visibility on `FeatureMetadata` via `quickAccessByDefault` (boolean, default false), with backward-compatible `quickAccess` builder and getter aliases.

#### Scenario: Feature specifies quickAccessByDefault
- **WHEN** a feature configures `quickAccessByDefault(true)`
- **THEN** `isQuickAccessByDefault()` and `isQuickAccess()` return true

#### Scenario: Feature omits quickAccessByDefault
- **WHEN** a feature does not configure `quickAccessByDefault`
- **THEN** `isQuickAccessByDefault()` and `isQuickAccess()` return false

### Requirement: Dual override HUD visibility persistence

The system SHALL persist user HUD visibility overrides in `QuickAccessFeature` using two independent string sets: `hidden` (for features with default true that user explicitly hides) and `shown` (for features with default false that user explicitly shows). Unset features SHALL fall back to their `quickAccessByDefault` metadata value.

#### Scenario: Default-on feature visible initially
- **WHEN** a feature has `quickAccessByDefault == true` and is neither in `hidden` nor in `shown`
- **THEN** `isFeatureVisible(id)` returns true

#### Scenario: Default-off feature hidden initially
- **WHEN** a feature has `quickAccessByDefault == false` and is neither in `hidden` nor in `shown`
- **THEN** `isFeatureVisible(id)` returns false

#### Scenario: User hides default-on feature
- **WHEN** user toggles a default-on feature off
- **THEN** the feature id is added to `hidden` and `isFeatureVisible(id)` returns false

#### Scenario: User shows default-off feature
- **WHEN** user toggles a default-off feature on
- **THEN** the feature id is added to `shown` and `isFeatureVisible(id)` returns true

#### Scenario: Reactivity on visibility changes
- **WHEN** either `hidden` or `shown` configuration updates
- **THEN** the QuickAccess HUD reactively reflows visible item buttons without rebuilding unchanged buttons

### Requirement: HUD button long-press dialog routing

The system SHALL delegate Quick Access HUD button long-press (>= 300ms) to `Feature#onQuickAccessLongClick(@Nullable Element anchor)` passing the active Quick Access HUD root element resolved dynamically at long-click time as the anchor. By default in `Feature`, `onQuickAccessLongClick` SHALL delegate to `onQuickAccessLongClick()`, which opens `getSettingDialog()` if available; if `getSettingDialog()` is null but `getMainDialog()` is non-null, it SHALL open `getMainDialog()`. Features MAY override `onQuickAccessLongClick` to customize hold behavior.

#### Scenario: Long-press opens setting dialog when present
- **WHEN** user long-presses (>= 300ms) a HUD feature button whose feature has non-null `getSettingDialog()`
- **THEN** `onQuickAccessLongClick` executes and that setting dialog is shown

#### Scenario: Long-press falls back to main dialog when setting dialog is null
- **WHEN** user long-presses (>= 300ms) a HUD feature button whose feature has null `getSettingDialog()` and non-null `getMainDialog()`
- **THEN** `onQuickAccessLongClick` executes and that main dialog is shown

#### Scenario: Long-press no-op when both dialogs are null
- **WHEN** user long-presses (>= 300ms) a HUD feature button whose feature has both dialogs null
- **THEN** no dialog is opened and no exception occurs

#### Scenario: Long-press anchor element is non-null when HUD is active
- **WHEN** user long-presses (>= 300ms) any feature button on the active Quick Access HUD
- **THEN** the anchor passed to `onQuickAccessLongClick(anchor)` is the non-null Quick Access HUD root element

### Requirement: HUD button click delegation to Feature

The system SHALL delegate Quick Access HUD button single-clicks directly to `Feature#onQuickAccessClick(@Nullable Element anchor)` passing the active Quick Access HUD root element resolved dynamically at click time as the anchor. In `Feature`, `onQuickAccessClick(@Nullable Element anchor)` SHALL delegate to `onQuickAccessClick()`, which defaults to toggling `setEnabled(!isEnabled())`. Features MAY override either method to customize click behavior.

#### Scenario: Default feature click toggles enabled state
- **WHEN** user clicks a feature button that uses default `Feature#onQuickAccessClick()`
- **THEN** the feature's enabled state is inverted (`setEnabled(!isEnabled())`)

#### Scenario: GodMode and TimeControl click toggles popup when in popup mode
- **WHEN** user clicks GodMode or TimeControl button in Quick Access HUD while in popup mode
- **THEN** the respective popup is toggled anchored to the active Quick Access HUD element

#### Scenario: GodMode and TimeControl click falls back to toggle when not in popup mode
- **WHEN** user clicks GodMode or TimeControl button in Quick Access HUD while not in popup mode
- **THEN** default click behavior is executed, toggling the feature's enabled state

#### Scenario: ChatFeature click toggles overlay collapse state
- **WHEN** user clicks the Chat button in Quick Access HUD
- **THEN** `ChatFeature` toggles its chat overlay collapse state (`collapsedConfig`)

#### Scenario: Anchor element is non-null when HUD is active
- **WHEN** user clicks any feature button on the active Quick Access HUD
- **THEN** the anchor passed to `onQuickAccessClick(anchor)` is the non-null Quick Access HUD root element

### Requirement: Display overlay delegation to DisplayGroup
The system SHALL configure `quickAccessByDefault=false` on `HealthBarFeature`, `RangeDisplayFeature`, `PathfindingFeature`, `BlockStatsDisplayFeature`, `TeamResourceFeature`, `VisualizerFeature`, `WavePreviewFeature`, and `ToggleRenderingFeature`, routing their default in-game quick access into `DisplayGroupFeature`. Those same eight features SHALL declare `displayGroup(true)` on their `FeatureMetadata`, so that display group membership and QuickAccess HUD exclusion are both driven by feature metadata rather than by a shared hardcoded id list. Users MAY still explicitly show any of these features directly on the QuickAccess HUD bar via `shownFeaturesConfig` in `QuickAccessFeature`.

#### Scenario: Display overlays hidden from default QuickAccess HUD
- **WHEN** QuickAccess HUD initializes with default configuration
- **THEN** individual display features (HealthBar, RangeDisplay, Pathfinding, BlockStatsDisplay, TeamResource, Visualizer, WavePreview, ToggleRendering) do not render separate buttons on the QuickAccess HUD bar

#### Scenario: User explicitly pins a display feature to QuickAccess HUD
- **WHEN** user enables a display feature in QuickAccess settings
- **THEN** that feature id is added to `QuickAccessFeature.shownFeaturesConfig` and appears directly on the QuickAccess HUD bar

#### Scenario: Display overlays are reachable through the display group
- **WHEN** `DisplayGroupPopup` is opened with default configuration
- **THEN** all eight display overlay features are present as buttons, because each declares `displayGroup(true)` and none is hidden

### Requirement: Quick Access settings entry from HUD gear
The system SHALL open the Quick Access settings dialog on a single tap of the settings gear button on the Quick Access HUD. The gear's long-press shortcut SHALL be removed. The Quick Access settings dialog SHALL provide a button that opens the full feature settings dialog (`FeatureSettingDialog`).

#### Scenario: Gear tap opens Quick Access settings
- **WHEN** the user taps the settings gear on the Quick Access HUD
- **THEN** the Quick Access settings dialog is shown, containing the Visible Features chooser

#### Scenario: Gear long-press performs no separate action
- **WHEN** the user long-presses (>= 300ms) the settings gear
- **THEN** no separate long-press behavior is triggered beyond the tap behavior

#### Scenario: Full settings reachable from Quick Access settings
- **WHEN** the user taps the open-full-settings button inside the Quick Access settings dialog
- **THEN** the full feature settings dialog (`FeatureSettingDialog`) is shown

### Requirement: Bulk visibility actions
`QuickAccessFeature` SHALL provide bulk visibility operations writing the existing `hidden` and `shown` config sets over the candidate pool of all registered non-development features excluding Quick Access itself:

- **Show all** — `shown` SHALL contain every candidate id and `hidden` SHALL be empty.
- **Hide all** — snapshot semantics: `hidden` SHALL contain the ids of every currently visible feature and `shown` SHALL be empty. Default-off features need not be written to `hidden`.
- **Reset to defaults** — both `hidden` and `shown` SHALL be empty, restoring `quickAccessByDefault` metadata visibility.

The operations SHALL execute immediately without confirmation or undo, and the HUD SHALL reactively reflow through the existing visibility signals.

#### Scenario: Show all
- **WHEN** the user activates Show all while any candidate feature is not visible
- **THEN** every candidate feature becomes visible on the HUD, with `shown` containing all candidate ids and `hidden` empty

#### Scenario: Hide all snapshot
- **WHEN** the user activates Hide all
- **THEN** no feature button remains on the bar except the settings gear, `hidden` contains the ids of previously visible features, and `shown` is empty

#### Scenario: Hide all preserves auto-appear for future default-on features
- **WHEN** the user activates Hide all and a later mod update introduces a new feature with `quickAccessByDefault == true` that was never explicitly hidden
- **THEN** the new feature appears on the HUD

#### Scenario: Reset to defaults restores metadata visibility
- **WHEN** the user activates Reset to defaults after hiding or showing features
- **THEN** visibility falls back to `quickAccessByDefault` metadata for every feature, while order, columns, opacity, and position settings are unchanged

#### Scenario: Reactivity
- **WHEN** any bulk action executes
- **THEN** the Quick Access HUD reactively reflows visible item buttons without rebuilding unchanged buttons

### Requirement: Bulk action controls in Quick Access settings
The Visible Features section of the Quick Access settings view SHALL provide immediate-action controls for Show all, Hide all, and Reset to defaults. All control labels SHALL come from bundle keys defined with descriptive comments in `assets/bundles/bundle.properties`.

#### Scenario: Controls render
- **WHEN** the Quick Access settings dialog is opened
- **THEN** Show all, Hide all, and Reset to defaults controls are displayed in the Visible Features section

#### Scenario: Empty bar after Hide all
- **WHEN** every feature is hidden from the HUD
- **THEN** the Quick Access HUD renders only the drag handle (or collapse toggle when collapsible) and the settings gear, without auto-collapsing

### Requirement: Curated default Quick Access HUD set
The default visible Quick Access HUD set for fresh installations SHALL be exactly five features via `quickAccessByDefault` metadata: quick-schematic-grid, smart-upgrade, display-group, god-mode, and time-control. All other eligible features SHALL ship hidden from the HUD by default while remaining pinnable through Quick Access settings. Features introduced by future changes SHALL NOT appear on the HUD by default unless their metadata declares `quickAccessByDefault(true)`.

#### Scenario: Fresh install shows the curated set
- **WHEN** the mod runs on a clean installation with default settings
- **THEN** the Quick Access HUD shows exactly quick-schematic-grid, smart-upgrade, display-group, god-mode, and time-control, plus the settings gear, filling a single row at the default column count

#### Scenario: Remaining features are off but pinnable
- **WHEN** the user opens Quick Access settings on a fresh installation
- **THEN** every feature outside the curated set is unchecked, and enabling any of them adds it to the HUD

#### Scenario: Display overlay gateway retained
- **WHEN** the Quick Access HUD is shown with default settings
- **THEN** display-group is present, keeping the eight display overlay features reachable from the HUD

#### Scenario: Future features default off
- **WHEN** a future change introduces a feature without `quickAccessByDefault(true)`
- **THEN** that feature does not appear on the Quick Access HUD until the user pins it

#### Scenario: Existing user overrides take precedence
- **WHEN** a user with pre-existing `hidden` or `shown` overrides loads the updated mod
- **THEN** their explicit overrides win over the new defaults for the features they touched

