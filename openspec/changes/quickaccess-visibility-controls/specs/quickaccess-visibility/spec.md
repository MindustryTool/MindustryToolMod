## ADDED Requirements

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
