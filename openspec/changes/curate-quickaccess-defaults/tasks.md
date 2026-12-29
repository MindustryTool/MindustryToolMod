## 1. Metadata flips

- [x] 1.1 Flip `quickAccess(true)` to `quickAccess(false)` in `ArmyControlFeature`, `TranslationFeature`, `AutoplayFeature`, `PrettyChatFeature`, `QuickRotateFeature`, `CalloutFeature`, `SmartDrillFeature`, `MapRulesFeature`, and `ChatFeature`; flip `quickAccessByDefault(true)` to `quickAccessByDefault(false)` in `FreeCameraFeature`
- [x] 1.2 Run the mod module test suite and confirm nothing asserts the old default-on list (`:mod:test`)

## 2. Verification

- [ ] 2.1 Run `:mod:check` and `:checkBundles` (no bundle changes expected; all guards must stay green)
