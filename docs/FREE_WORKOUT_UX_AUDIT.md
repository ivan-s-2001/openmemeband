# Free workout UX audit

Scope: live, independent workouts in both Android variants. Reuse the native ActionPage, DetailCard, RowGroup, PillButton and EqualHeightCards system.

| Scenario | Finding and correction |
|---|---|
| Start / empty state | The title now matches the Free workout entry point, while the initial action names the single exercise being added, not a bulk selection. |
| Search / choose | Suggestions appear immediately below the name, before metrics. Selecting a known exercise keeps its fixed units, prefills previous actuals, and moves focus to the appropriate number field. Typing remains editable; autocorrect is off for the exercise name. |
| Unknown exercise | Choose its measure and add it before knowing its numbers. Empty fields stay empty for a new free exercise; incomplete input is not silently discarded. Programs/history still require valid data. |
| Add from catalog | Both individual exercises and supersets use free-flow rules in a free workout; no accidental switch to fixed planning. |
| Record a strength set | Common weight/reps fields and explicit logging; facts remain distinct from suggested values. Previous real values remain available. |
| Cardio | Start the timer even before a planned duration is known; record measured time explicitly. |
| Superset | Ordered member cards; all collapse when the last exercise is logged. Review stays explicit. A participant added in a later round still starts at personal set 1. Distinguish creating a superset, adding a member, starting a round and finishing it. |
| Rest / pause | The idle control clearly opens rest settings; active rest remains a timer. Footer actions share equal height and use a two-row layout on narrow screens. |
| Edit / finish | Recorded sets remain editable. A pause hides early block finishing; unfinished exercises trigger a workout-specific confirmation, and only recorded facts are saved. |
| History/program | Shared exercise input still requires a valid target; the free-only blank-start change does not invent history entries. |

Verification: regression cases added for empty-start, free catalog selection, cardio timer, and personal set numbering; existing round, editing and storage tests retained. Android build and device validation are separate from source-level checks.
