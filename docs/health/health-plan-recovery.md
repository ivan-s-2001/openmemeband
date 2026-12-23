# Shared profile plan persistence

V23 adds a singleton SQLite recovery journal. No existing records are migrated,
deleted, recomputed or assigned new dates. The table is present in both fresh
creation and the additive upgrade path and is part of the ordinary DB backup.

A user-confirmed questionnaire save first writes optional new manual measurement,
nutrition settings and commit-day targets, and expected/desired DataStore profile
and goal fields in one SQLite transaction. If the date changes before commit,
rollback. If the process stops after SQLite commit, the journal remains durable.
Recovery before profile use at app startup (both editions), questionnaire load,
or profile save applies only the pending DataStore fields via atomic comparison
and merge, and acknowledges only the matching operation ID. It never writes
weight or food targets during recovery; subsequent local measurements, diary
records, targets and unrelated profile settings remain untouched. Repeating
recovery after DataStore commit before acknowledge detects already-applied state.

If owned fields diverge from both expected and desired, the journal is marked
conflicted and never replayed (even on an ABA change). Profile shows a review
notice; only a new explicit questionnaire save may replace it. A malformed
journal cannot be guessed or silently applied.

Failure checks: pure Kotlin tests simulate interruption before/after DataStore
apply/ack, matching and conflicting fields, unrelated later edits, and durable
conflict behavior; synthetic SQLite harness exercises rollback after each of
four writes and that acknowledgment preserves late nutrition/weight edits.
This is not a real Android instrumentation or process-kill test. In particular,
startup/migration timing and WAL durability under sudden power failure should
be verified on device. SQLite and DataStore cannot present a truly simultaneous
cross-store snapshot during a save, but successful recovery is idempotent and
does not overwrite later writes; the app recovers before presenting the profile
on normal startup.
