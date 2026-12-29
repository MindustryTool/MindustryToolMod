## MODIFIED Requirements

### Requirement: Web Features Display in Feature Settings
`FeatureSettingsView` SHALL render a dedicated "Web Tools" section in its scrollable container beneath the game features list. Web features MUST be rendered using `WebFeatureCard` components adhering to Solim declarative UI patterns and matching the height (`unit(60)`) of in-game feature cards.

#### Scenario: Section visibility
- **WHEN** `FeatureSettingDialog` is opened from the main menu, the in-game pause menu button, or the open-full-settings button inside the Quick Access settings dialog
- **THEN** the Web Tools section is displayed below the Mod Features section with its section header

#### Scenario: Card content presentation
- **WHEN** a web feature card is rendered
- **THEN** it displays the tool icon, localized title, localized description, a distinct web tool badge, and an external link button
