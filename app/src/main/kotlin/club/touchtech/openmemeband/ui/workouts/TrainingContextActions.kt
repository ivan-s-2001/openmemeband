package club.touchtech.openmemeband.ui.workouts

import club.touchtech.openmemeband.training.GymDraft

/** These are visibility rules, not substitutes for the reducer's validation. */
internal fun gymCanAdd(draft: GymDraft): Boolean = draft.pausedAt == null && draft.cardioStartedAt == null
internal fun gymShowDefaultRest(draft: GymDraft, remaining: Int): Boolean = gymCanAdd(draft) && remaining == 0
internal fun gymCanFinish(draft: GymDraft): Boolean = draft.entries.isNotEmpty() && draft.cardioStartedAt == null
