# DESIGN.md: Aurel Server

The direction source for the `unprompted` skill (`.claude/skills/unprompted`, rule D-01). The app is built with
Android Views; every colour, radius and control comes from `AppTheme` and `UiKit`. Do not add a second palette or
hardcoded colours in screens.

## Direction
Aurora Minimal + Neon Glass (closest built-in archetype: `glass`). Calm, bright surfaces, one restrained
blue/violet accent, rounded cards, subtle glass only where it carries meaning. A phone server app: compact density,
status first.

## Palette roles (`AppTheme`)
| Role | Getter | Notes |
|---|---|---|
| canvas | `bg()` | Light `#F7F7FA`, dark `#07080B`, AMOLED `#000000` |
| surface | `card()`, `inner()` | Two levels only |
| ink | `text()`, `textSecondary()`, `textMuted()` | All ≥ 4.5:1 on every surface |
| border | `outline()`, `outlineStrong()` | |
| accent | `accent()`, `onAccent()`, `accentContainer()` | One of 8 presets or Material You; default Violet |
| status | `success()`, `warning()`, `danger()` | Never the only signal: pair with text or an icon |

`AppThemeContrastTest` enforces WCAG AA for every mode × accent. Run it after any palette change.

## Type
System sans (`sans-serif`, `sans-serif-medium`, bold) plus `monospace` for addresses and keys. Sizes come from
`UiKit` (`display`, `title`, `subtitle`, `body`, `caption`, `overline`, `mono`).

## Spacing and shape
4/8 dp scale. Radii: `UiKit.R_CARD` 18, `R_INNER` 12, `R_PILL`.

## Controls
- Touch targets ≥ 48dp (`UiKit.button`, `buttonRow`); chips ≥ 40dp tall with 8dp gaps.
- Icon-only controls need a `contentDescription` (and a tooltip on API 26+).
- Every visible label has an Arabic translation in `assets/i18n_ar.json`; addresses and keys stay LTR in RTL.

## States
Use `UiKit.loading`, `UiKit.empty` and `UiKit.error` (what happened + what to do next) instead of ad-hoc views.

## Ownable element
The server status hero on Home: live service health and the LAN address of this phone, front and centre.

## Product rule
Aurel Server is standalone: no screen may require or advertise a separate client app. The LAN API is opt-in.
