package club.touchtech.openmemeband.training

/** Explicit equipment only; don't guess where a legacy movement name is ambiguous. */
internal fun equipmentFor(id: String): Set<GymEquipment> = when (id) {
    "treadmill", "bike", "elliptical", "rowing", "stair_climber", "leg_extension", "leg_curl", "leg_press",
    "abduction", "adduction", "hack_squat", "assisted_pull_up", "assisted_dip", "pec_deck", "rear_delt_machine" -> setOf(GymEquipment.MACHINE)
    "front_squat", "deadlift", "sumo_deadlift", "barbell_row", "barbell_overhead_press", "barbell_curl" -> setOf(GymEquipment.BARBELL)
    "barbell_bench_press", "decline_press", "close_grip_bench_press", "hip_thrust" -> setOf(GymEquipment.BARBELL, GymEquipment.BENCH)
    "goblet_squat", "lunge", "step_up", "dumbbell_row", "dumbbell_overhead_press", "front_raise", "reverse_fly", "shrug", "wrist_curl", "reverse_wrist_curl",
    "hammer_curl", "triceps_kickback" -> setOf(GymEquipment.DUMBBELL)
    "dumbbell_bench_press", "incline_dumbbell_press", "dumbbell_fly" -> setOf(GymEquipment.DUMBBELL, GymEquipment.BENCH)
    "lat_pulldown", "close_pulldown", "cable_fly", "triceps_pushdown", "cable_kickback", "straight_arm_pulldown",
    "face_pull", "cable_curl", "cable_crunch" -> setOf(GymEquipment.CABLE)
    "bodyweight_squat", "push_up", "crunch", "glute_bridge", "plank", "side_plank", "leg_raise", "dead_bug", "bird_dog", "mountain_climber",
    "walking", "running", "pull_up", "chin_up", "dip", "hanging_knee_raise" -> setOf(GymEquipment.BODYWEIGHT)
    else -> emptySet()
}
