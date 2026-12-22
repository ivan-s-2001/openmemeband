package club.touchtech.openmemeband.health

import club.touchtech.openmemeband.protocol.features.UserProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

suspend fun HealthStore.currentHealthProfile(profile: UserProfile?): HealthProfile =
    withContext(Dispatchers.IO) { HealthProfile(profile, bodyMeasurements(1).firstOrNull()?.value) }
