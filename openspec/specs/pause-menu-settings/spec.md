# pause-menu-settings Specification

## Purpose

In-game pause menu entry to the full Mindustry Tool feature settings dialog, injected into Mindustry's pause menu (`Vars.ui.paused`) once per process on both mobile and desktop. Created by archiving change quickaccess-visibility-controls.

## Requirements

**Source: quickaccess-visibility-controls**

### Requirement: Pause menu settings button injection
The system SHALL inject a Mindustry Tool button into Mindustry's in-game pause menu (`Vars.ui.paused`) that opens the full feature settings dialog (`FeatureSettingDialog`). The button SHALL be registered once per process from `Main` on `ClientLoadEvent`, SHALL be present on both mobile and desktop layouts, SHALL be idempotent across repeated pause-menu shows, and SHALL NOT depend on any feature being enabled.

#### Scenario: Button appears in pause menu
- **WHEN** the player opens the in-game pause menu
- **THEN** a Mindustry Tool button is displayed alongside the existing pause menu buttons on both mobile and desktop

#### Scenario: Button opens full feature settings
- **WHEN** the player taps the pause menu Mindustry Tool button
- **THEN** the full feature settings dialog (`FeatureSettingDialog`) is shown

#### Scenario: Injection is idempotent
- **WHEN** the pause menu is opened multiple times in one session
- **THEN** exactly one Mindustry Tool button exists in the menu

#### Scenario: Available regardless of feature state
- **WHEN** all features, including Quick Access, are disabled
- **THEN** the pause menu Mindustry Tool button is still present and functional

### Requirement: Pause menu button localization
The pause menu button label SHALL be resolved through a bundle key defined with a descriptive comment in `assets/bundles/bundle.properties`.

#### Scenario: Localized label
- **WHEN** the pause menu is displayed
- **THEN** the button text is resolved via `Core.bundle`
