package club.touchtech.openmemeband.ui.today

/** Three compact cells fit standard small screens; scale up to rows before text is squeezed. */
internal fun shouldStackHomeGoals(count: Int, availableDp: Float, fontScale: Float): Boolean =
    count > 1 && (fontScale > 1.15f || availableDp < count * 76f + (count - 1) * 8f)
