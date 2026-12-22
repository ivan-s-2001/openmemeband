package club.touchtech.openmemeband.ui.nav

/** Stable tab identities shared by the shell. Profile belongs only to the standalone nutrition edition. */
enum class Tab { TODAY, TRENDS, WORKOUTS, NUTRITION, DEVICES, PROFILE }

internal fun editionTabs(nutritionOnly: Boolean): List<Tab> =
    if (nutritionOnly) listOf(Tab.NUTRITION, Tab.TRENDS, Tab.WORKOUTS, Tab.PROFILE)
    else listOf(Tab.TODAY, Tab.TRENDS, Tab.WORKOUTS, Tab.NUTRITION, Tab.DEVICES)

/** Older device shortcuts in the standalone edition now lead to its profile hub. */
internal fun editionTab(request: Tab, nutritionOnly: Boolean): Tab =
    if (request in editionTabs(nutritionOnly)) request
    else if (nutritionOnly && request == Tab.DEVICES) Tab.PROFILE
    else editionTabs(nutritionOnly).first()
