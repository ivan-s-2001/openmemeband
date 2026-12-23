# Training interface consistency pass

Exact baseline remote 52a42b493678a1937ce944897d25f4cd7e3fd7a0,
tree 0502a0c702a6e0856e6f37ac05fcfd1485d4f724 (equivalent local 89d5ac0).
Both editions use the same manual training UI. Device-only controls remain
conditional on the existing full edition. No workout reducer, timer, membership
ledger, navigation contract, schema or recorded facts changed.

| Screen / scenario | Compared with existing application | Outcome |
|---|---|---|
| Training tab header and date strip | Home TabHeader and DayStripRow | Retain shared cells and plan/fact marks; date picker has 44dp target and named action, no redundant separate caption. |
| Current gym membership | Native RowGroup/NavRow with IconTile | Move one compact summary above free/program tiles. Active count is real current term, not selected historical date. Show finite visits remaining/unlimited, validity and renewal state; upcoming/exhausted/expired cannot claim usable visits. One tap opens existing membership management. No tariffs, price or action overload in tab. Active workout resume stays first when necessary. |
| Free workout / programs | Today Tile, TileTitle, TileChevron, mirror corners, palette, 12dp gap, typography | Use same actual reusable header and arrow placement. EqualHeightCards with wider minimum for long Russian words; at narrow width or big fonts stack rather than breaking text/competing icons. Free hidden if another workout is active or browsing another date, as before. Programs remain available. |
| Active resume strip | Today's native navigation row | Replace duplicate large title + CTA with one tappable row; accurate number of exercises/sets (not "groups" for exercise count). |
| Training calendar's upcoming/completed and device rows | Native grouped list | Same icon/row vocabulary; upcoming marked explicitly; prior sessions summarized by status, duration and actual sets. Calendar date is already in its header, no duplicated date or 2 mini-metric cards on every row. History and schedule likewise have date sections. |
| Programs list | PushedScreen, OmbTopBar, RowGroup | New program in the top bar when list nonempty, primary create button only in empty state. Distinct loading/empty. Program detail still opens its existing ActionPage with history and planned blocks. |
| Program editor and scheduling forms | ActionPage, FilledField, SectionTitle, NavRow, OmbSheet, PillButton | Group management inside the form, no long action competing with heading in one row. Fixed Save and Add remain available. Plan/scheduling and reorder/group/superset behavior preserved. |
| Active workout and empty workout | ActionPage, DetailCard, shared field styles, semantic colors, equal-height actions | Existing stable unified screen is retained, no new route, no change to workout progression. Recorded sets precede active form, group partners remain compact, timers in persistent bottom controls hidden by IME. Avoid changing these interaction decisions merely for stylistic consistency. |
| Exercise catalog / search / create and details | PushedScreen, SearchField, RowGroup, canonical TrainingExerciseRow, native sheet | Existing shared components already in use; muscle categorization/visual map and precise anatomy detail handled separately in concurrent focused work. No changes here by this patch. |
| Exercise/history editing and normalization | native ActionPage/OmbSheet, compact rows, explicit correction/delete confirmations | Existing fact boundaries and user interaction retained, no destructive restyling. |
| History details and progress charts | DetailCard, CardHeader, EqualHeightCards, native Bars | Maintain actual historic evaluations and labels, date-grouped list now compact. No fake progression or duplicated metrics. |
| Membership management/detail/history/tariffs | Existing PushedScreen, RowGroups, native sheets, visit ledger and progress Track | Root summary does not duplicate or replace this screen. Purchase, correction and undo stay there. |
| Watch/GPS route and sports detail | Same list/top bar/chart vocabulary | Full edition only, unchanged recording/export/sync. Lite keeps manual workflow. |

## Responsive check

Home card titles use Nunito 15sp/800; "Свободная" and "тренировка" are
approximately 75–80dp each at normal scale even before the heavier font weight,
plus the 32dp tile padding, 18dp icon, 24dp chevron, two 6dp gaps. Use 172dp
minimum cell width rather than the previous 128dp (which would break words or
move icon/title onto separate vertical levels). A 393dp screen with 16dp gutters
gives 361dp content and two equal-height tiles; a 360dp screen has 328dp content
and uses full-width tiles, as does a large accessibility font. This is a
deliberate long-label adaptation of the same Home visual system.

This pass is not a full native-device visual QA. A schematic uses the actual
palette/fonts and layout geometry, not an Android screenshot; the pure
presentation tests cover active/upcoming/ended/unlimited/multiple memberships,
renewal and responsive thresholds. Android CI/app-on-phone is still needed for
actual Compose and font-scale interaction. Future design QA should focus on
very long custom program names with multiple toolbar actions and the density
of large historical set grids, without changing active-session interactions
already accepted by the user.
