## Context

Fifteen features currently declare `quickAccessByDefault` true, so a fresh install renders ~16 HUD buttons — three rows at the default six columns. The visibility model from `quickaccess-all-features` (dual `hidden`/`shown` overrides + metadata default) and the bulk controls from `quickaccess-visibility-controls` already let users curate the bar; only the shipped defaults are wrong.

## Goals / Non-Goals

**Goals:**

- A curated five-feature default set that lands on exactly one row (5 + settings gear = 6 cells at the default column count).
- Future features ship default-off unless their metadata consciously opts in.
- Zero new mechanisms — defaults stay a pure metadata concern.

**Non-Goals:**

- No importance/priority flag in code — "important" is a curated choice of `quickAccessByDefault(true)` values.
- No per-platform or per-orientation defaults.
- No migration machinery for existing installs.
- No change to HUD eligibility (all non-development features remain pinnable).

## Decisions

### Reuse `quickAccessByDefault` metadata

The curated set is expressed purely through existing metadata flags. No new concept, no new persistence, no new code path — `QuickAccessFeature.isFeatureVisible` and the settings checklist behave identically.

### The curated five

quick-schematic-grid, smart-upgrade, display-group, god-mode, time-control. Five features plus the settings gear fill exactly one row at the default column count (6). display-group is retained because it is the sole HUD gateway to the eight display overlay features; the remaining four are the highest-frequency utility toggles. Everything else ships hidden but one checkbox away.

### Existing installs: no migration

Users without visibility overrides see the curated set after updating — that is the point of better defaults. Users with any `hidden`/`shown` override keep it: the dual-override model already guarantees explicit choices win over metadata defaults.

### Spec deltas where values were pinned

`free-camera` and `map-rules` specs pin their old default values and get MODIFIED deltas. Copying the free-camera requirement exposed pre-existing staleness (its icon and `enabledByDefault` fields drift from the code); that is out of scope and left untouched.

## Risks / Trade-offs

- [Players who relied on chat or free-camera on the bar lose them after update] → one checkbox re-pins any feature; Show all restores everything; the pause-menu button and keybinds provide non-HUD access.
- [The curated set is opinionated] → it is pure metadata; future changes adjust it consciously through the pinned `quickaccess-visibility` requirement.
- [free-camera spec staleness] → pre-existing, flagged, out of scope.

## Migration Plan

None. Rollback is a plain revert of the ten metadata lines.

## Open Questions

None — the curated set was confirmed by the user.
