# Active workout UX, native adaptation
Reference: upstream skulptapp/skulpt 538363e70d8cf5a9832eddf4e9d06a6e931446cb; official App Store listing https://apps.apple.com/us/app/skulpt-gym-workout-tracker/id6749158262 (screenshots 1 and 2 inspected).
- `src/screens/workouts/workout/components/{exercise,exercise-set,actions,stats}/index.tsx` displays compact exercise rows, planned/actual chips, current position, session stats and persistent action controls.
- `src/screens/workouts/exercise/components/{header,set-item,actions,rest,stats}/index.tsx` displays ordered approaches in one list: completed/current/future, compact tracking values, persistent navigation and log control.
- Unlike Skulpt's automatic advance after rest, our next approach is explicitly started by the user; changing an entry never starts a timer. Exercise browsing remains independent of the actual training cursor.
- Old active panel had an isolated large form, unrelated repeated history and excessive controls; opening exercise by ID alone confused repeated occurrences of the same exercise. New routes use block + exercise identity.

| Screen / element | Native component |
|---|---|
| Overview / exercise header | OmbTopBar; ActionPage shares PushedScreen / NutritionPage gutters |
| Session/exercise metrics | DetailCard; adaptive EqualHeightCards, native typography and surface |
| Exercise list | RowGroup; InfoChip; native dividers |
| Set list | RowGroup; current row primaryContainer, content onPrimaryContainer; done check; future textSecondary |
| Entry | FilledField via NumberField; flexible row or stack at narrow font/width |
| Actions | persistent native PillButton and 48dp icon buttons; no overlay over content |
| Rest settings / correction | OmbSheet with native fields, explicit actions |
| Programs, exercise library, history, progression | current TabHeader/PushedScreen, RowGroup, DetailCard, existing charts and filter controls; no parallel theme |
| Membership | existing native cards and sheets |

Both flavors share these screens; live BPM is shown only when the full flavor receives a connected device measurement. Source reference only, no copied GPL code/assets. Full Android rendering and phone interactions must be verified via CI/device, not inferred from source screenshots.
