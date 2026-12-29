## MODIFIED Requirements

### Requirement: Map Rules Feature Registration
The mod SHALL register a `MapRulesFeature` under `mindustrytool.features.rules` that extends `Feature`, is pinnable to the QuickAccess HUD bar, and persists its configuration.

#### Scenario: Feature registered and hidden from QuickAccess by default
- **WHEN** the mod initializes on client load
- **THEN** `MapRulesFeature` is registered in `FeatureManager` with `quickAccess(false)` and does not appear on the QuickAccess HUD bar until the user pins it in Quick Access settings.

#### Scenario: QuickAccess click opens rules dialog
- **WHEN** the player clicks the Map Rules icon in the QuickAccess HUD bar after pinning it during gameplay
- **THEN** `MapRulesDialog` opens displaying the active map's rules.
