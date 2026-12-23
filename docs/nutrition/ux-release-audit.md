# Nutrition edition: UX release audit

Baseline: 0.0.64 / c95f45d0bcf782b4509d6a9a7955e1002db3806e. Shared native Android source, no duplicated edition implementation.

## Design contract
- Existing Omb theme, Nunito UI / Bricolage figures, semantic surface/accent and on-colors; no arbitrary outlines or extra themes.
- A single purpose per screen; primary action visible, secondary actions below the main content or in native header/context. Forms keep the same gutter and footer. Day and data origin remain visible. Explicit local/offline states; no unknown nutrient treated as zero.
- 48dp touch targets where feasible; text must wrap, cards in a row match tallest card, narrow/large-font layouts reflow. Keyboard/short screen keeps action reachable by scrolling. Use native vector glyphs, role/label and selected state.

## First code review and concrete findings
| Area | Finding | Correction / verification scope |
|---|---|---|
| Diary date | Previous weeks and today were hidden in accessibility custom actions/whole-page horizontal swipe; date could change accidentally and no month/year context. | Visible previous/next/today, current date, date picker; no future selection; shared day strip scroll with selected cell kept visible. |
| Diary | Water (secondary for this family) preceded meals; catalog label disappeared on compact layout; two header actions crowded. | Meals first, water remains collapsed, visible product library label. |
| Meal | Copy competed with recorded foods; extras sat before food rows. | Recorded rows follow total, extra coverage and copy after rows; add stays sticky. |
| Food lookup | Search field followed three secondary actions; secondary tiles crowded matching results; the tiny search glyph did not explain how to request more; local snapshot calculation started for every key. | Search first, methods visible when blank, scanner available while typing, explicit “Find more products” action and IME search; 180ms local-only debounce and loading state, no automatic network requests. |
| Product editor | Four single-row macros caused excessive scrolling, disabled save lacked actionable guidance, Back silently dropped edits, share could describe old facts. | Responsive two-column entries, required/range guidance, confirm discarding changes, hide share when draft diverges. |
| Prepared dishes / recipe | Verified shared collection, named batch vs template, staged ingredient picking/yield, stock actions, deletion and historical consistency contracts. | Keep working model; check form footers, header/action layout and long labels; no rewrite of ledger. |
| Shopping | Form/action detached; pencil hidden behind arrow. | Single native group and clearer edit glyph. |
| Weight | Period filters preceded latest measurement, including for daily logging. | Current value/action first, period immediately above trend. Existing body analysis and target computation unchanged. |
| Profile & onboarding | Fixed side-by-side measurements; large translated titles crowd toolbar. | Responsive summary; adaptive toolbar and form/keyboard behavior shared with onboarding. |
| Family | Profile surfaced conflict but family page status ignored it, resolution paths buried. | Status prioritizes issues; direct links to stock and products; no sync protocol or external service changes. |
| Trainings | Same day row and top action bar must honor larger text and small screens; avoid watch-only route. | Shared responsive component fixes; preserve current class/program/superset/membership model. |
| Settings and backups | Standard groups, permission dialogs, local backups, updater. | Shared pushed screen IME inset; verify navigation and no duplicate wearable controls in slim edition. |
| Accessibility | 44dp custom taps and bottom nav truncation; long toolbar title had to compete with actions; duplicate footer layout. | 48dp pill/summary taps, wrap nav labels, toolbar fallback, common responsive ActionPage. |

## Test gates
Run real disposable Android emulators with synthetic data (no personal database), network disabled. Exercise at least two passes, address failures before stable publication. Check small portrait, landscape with keyboard, Russian long labels, dark theme and larger text, keyboard focus, opening/back, persistence, offline search, edits, QR/share entry points, no crashes. Full edition gets regression pass because source is shared. Physical-scale, two-phone Bluetooth/LAN and camera operation cannot be verified solely by emulator; do not imply otherwise.

## Follow-up visual review of actual pre-change APK screenshots
Reviewed original baseline 0.0.63 Android artifact (fresh diary, empty breakfast, product editor, amount editor, weight, profile, questionnaire, shopping, 360dp / font 1.15). The kitchen shortcut group fell back to three enormous list rows on an ordinary phone, so even the diary header was below the first viewport. The full-width setup-profile button dominated the screen though goals were already available from the summary. Four tall macro inputs repeated in the label editor and quick-entry flows. Follow-up patch integrates profile setup in the summary, restores compact three kitchen/action forms when label space permits, shares one responsive core-nutrient form across product, recipe estimate, manual quick meal and OCR review, and protects dirty quick-meal drafts. Preserve larger-text fallback and optional nutrient warnings; inspect runtime candidate captures again in the second cycle.


## Cycle 1 device observations and correction
API 35 two 2 GB emulators, run 51430781904: full 24 verified steps, nutrition 25, both compiled, full Kotlin style/unit tests passed. Real screenshots verified visible calendar navigation/date picker, compact water, product edit/discard, portion and persistence, weight first, profile, shopping, recipe saved and preparation entry. Failure at the next ingredient picker: automation accidentally chose the duplicate non-actionable ingredient name and then entered text into the search field instead of selecting the saved product result. The failed UI hierarchy additionally exposed covered diary and tab controls while the pushed picker was on top. Second correction hides underlying screens from accessibility while preserving visual/back-state animation, and resolves seeded ingredient searches locally before any explicit online lookup. The next audit selects the clickable product result with its nutrition facts rather than a heading/input, confirms the dish yield, deduction and diary copy, and verifies the hidden background navigation.
