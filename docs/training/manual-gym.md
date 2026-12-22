# Manual gym training

The Workouts tab contains the manual training controls and a single chronological
history of manual training logs and band-recorded workouts. The latter are still
read from the existing band workout tables. Manual logs never write to that
table, export a made-up band workout, or add estimated calories to daily totals.

- Start with no workout plan, add an exercise or choose two/three exercises as a
  superset/triset (a circuit can contain two to six). Recent exercises are offered
  as quick actions. Exercises, muscles and units have stable catalog IDs.
- Enter actual repetitions and kilograms (or kilograms of assistance), or
  record an actual cardio duration / explicitly start the cardio timer.
- After logging a set, a rest deadline is stored. Groups rest after the last
  exercise of a round. The next exercise/round is displayed, never silently
  started or logged. A previous set can be corrected while resting.
- Workouts can pause/resume. Running rest and cardio times shift on resume;
  these deadlines and completed sets persist across process recreation.
- Finish saves a completed record, atomically deleting its draft. Discarding an
  unfinished draft requires a separate confirmation. Rest countdowns are only
  displayed in the foreground; no background alarm or notification is supplied.
- Live BPM while the workout screen is visible uses the existing band's
  realtime read stream. It is not a custom bracelet control protocol or a
  newly collected heart-rate series. No unsupported band-side writes.

The schema-6 manual_training_records table shares the existing health
database and backup snapshot; no account or additional user profile is created.
Its draft and completed records contain a versioned JSON payload. Repetitions,
mass in integer grams and duration in seconds are factual manual data.
