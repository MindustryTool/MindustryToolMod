## ADDED Requirements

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
