# Cross-edition UI audit (after 0.0.70)

Scope: shared Compose components and their consumers, all root tabs and pushed pages. Keep the existing visual language and functionality; address observed layout failures rather than introduce new decorative patterns.

| Finding in source | Resolution |
|---|---|
| Calendar layout repeated in training and health; week range placement can drift. | One CalendarWeekLayout, range and controls above dates. |
| The list-row trailing control was capped at 132 dp; cycle steppers alone needed more than that. | Measure the actual available width and move the action down when the text would be crushed. |
| Three fixed 44 dp selectors in notification rules and display settings ignored larger Cyrillic labels. | Shared measured Segmented component. |
| Time cards were fixed-height, paired on narrow viewports. | Shared flexible TimeField and equal-height adaptive grid. |
| Weekday repeat buttons were seven fixed 44 dp cells (308 dp) even when the editor had 288 dp or less. | Seven accessible cells; balanced wrapped rows when necessary. |
| App notification picker used a single line and 60 dp fixed row; configure target was only 36 dp. | Wrapped title, minimum-height row, 48 dp configure target. |
| Two connected-band actions clipped long text, had custom button styling. | Shared PillButton and adaptive equal-height grid. |
| World clock city search duplicated the existing search component. | Same input component as exercises, food and application search. |
| Notification/review nudge and snackbar squeezed copy between icon and a wide action. | Measured adaptive row, actions stack when required and close remains a full tap target. |
| QR type chips / band choices and extended actions used fixed text heights. | Minimum heights and vertical padding allow wrapping. |

Do not treat this static pass as exhaustive device coverage. Debug-only emulator fixtures test affected shared components without a paired wearable; actual watch firmware settings, hardware interaction, and Bluetooth state transitions must be checked on physical devices. No changes to stored health records or device commands are required for these layout repairs.
