# Shared Android components

Both editions use the same Compose UI and theme. Prefer the actual component over repeating its appearance.

| Pattern | Component |
| --- | --- |
| Root or pushed page | TabScreen, TabHeader, HealthTabHeader, PushedScreen, OmbTopBar |
| Navigable or static data tile | TileCard; TileTitle / TileHeading, TileChevron |
| Chart with inner decorations | TileCard(chart = true), DetailCard |
| Special row/box shape | ombSurface with OmbShapes tokens (keep the layout slot for meaningful differences) |
| Side-by-side tiles | EqualHeightCards, equal height determined by the tallest card; wrap on narrow screens |
| Settings and information rows | RowGroup, ListRow, NavRow, SwitchListRow |
| Actions | PillButton, InfoButton, DeleteButton / DeleteIconButton |
| Read-only status | InfoChip, StatusBanner |
| Text/numeric input | FilledField with numericInput where applicable |
| Calendar | RollingWeekStrip, DayStripRow, localizedWeekdayLabel |

Use the same roles, shape tokens, typography, and actions across screens; use different slots and colors only for data hierarchy. For small controls and data graphics preserve their appropriate sizes. Never add a new hand-drawn copy of a shared component. Russian labels wrap; accessibility touch targets are retained. The static component guard runs in CI; emulator journeys cover real screens.

Root calendar pages use separate header and calendar TabScreen items: the standard list gap is the only title-to-calendar spacing. Section headings identify tabs; selecting another date does not rename a tab. At large font sizes the common header stacks actions, rather than wrapping a narrow title into their space.

Week navigation and the seven date buttons use CalendarWeekLayout, in that order. Repeating weekday toggles are not the calendar: they wrap into balanced rows at small widths so no day becomes an unusable sliver. Use the shared Segmented selector for settings too, rather than a fixed-height track. List/action rows measure the full trailing control; the shared adaptive layout moves wide actions beneath labels without losing their controls.
