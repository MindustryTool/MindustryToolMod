## MODIFIED Requirements

### Requirement: Free Camera Feature Lifecycle & Metadata
The system SHALL register a dedicated `FreeCameraFeature` under `mindustrytool.features.freecamera` extending `Feature`. The feature SHALL have metadata ID `"free-camera"`, icon `FileIcon.of("camera.png")`, order 6, `enabledByDefault(true)`, and `quickAccessByDefault(false)`.

#### Scenario: Feature registered and enabled by default
- **WHEN** the mod is loaded on a clean installation
- **THEN** `FreeCameraFeature` is registered in `FeatureManager` and `isEnabled()` returns `true`

#### Scenario: Hidden from QuickAccess HUD by default
- **WHEN** the player enters gameplay with default settings
- **THEN** no Free Camera icon button appears on the QuickAccess HUD bar until the user pins it in Quick Access settings
