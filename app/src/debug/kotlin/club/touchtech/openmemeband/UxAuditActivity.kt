package club.touchtech.openmemeband

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.health.BodyMeasurement
import club.touchtech.openmemeband.health.FatEstimateInputs
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.MeasurementSource
import club.touchtech.openmemeband.health.recordBodyMeasurement
import club.touchtech.openmemeband.protocol.household.LegacyScaleFatEstimator
import club.touchtech.openmemeband.ui.alerts.TimeField
import club.touchtech.openmemeband.ui.band.DayCircles
import club.touchtech.openmemeband.ui.components.EqualHeightCards
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.NudgeCard
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.Segmented
import club.touchtech.openmemeband.ui.components.TabHeader
import club.touchtech.openmemeband.ui.components.TabScreen
import club.touchtech.openmemeband.ui.lists.Stepper
import club.touchtech.openmemeband.ui.theme.OpenMemeBandTheme
import java.time.Instant
import java.util.Locale

/** Disposable test APK only; never merged into the production tree. */
class UxAuditActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        check(packageName.endsWith(".debug"))
        val now = Instant.now().epochSecond
        if (intent.getBooleanExtra("seed", false)) {
            val store = HealthStore.get(this)
            listOf(82.0, 81.0).forEachIndexed { index, weight ->
                val input = LegacyScaleFatEstimator.Input(weight, 500.0, 175, 35, 1)
                val fat = requireNotNull(LegacyScaleFatEstimator.estimate(input))
                store.recordBodyMeasurement(BodyMeasurement(now - (3 - index) * 86400L, weight,
                    fat.fatPercent, 500.0, MeasurementSource.BLE, "ux71-$index",
                    FatEstimateInputs(LegacyScaleFatEstimator.ALGORITHM_ID, 175, 35, 1)))
            }
            // Latest reading has weight only; composition must stay associated with its older observation.
            store.recordBodyMeasurement(BodyMeasurement(now - 60, 80.0, sourceId = "ux71-manual"))
        }
        setContent {
            OpenMemeBandTheme {
                var count by remember { mutableIntStateOf(28) }
                var days by remember { mutableIntStateOf(0) }
                var mode by remember { mutableIntStateOf(0) }
                TabScreen {
                    item { TabHeader("Проверка компонентов") }
                    item {
                        NudgeCard(R.drawable.ic_sync, "Очень длинное название уведомления", "Дополнительная информация остаётся читаемой",
                            "Открыть настройки", { mode = 1 }, "Закрыть подсказку", { mode = 2 })
                    }
                    item {
                        RowGroup {
                            row {
                                ListRow("Продолжительность цикла", trailing = {
                                    Stepper(count, 20..40, "$count дней") { count = it }
                                })
                            }
                        }
                    }
                    item { DayCircles(days, Locale.forLanguageTag("ru-RU")) { days = days xor it } }
                    item {
                        Segmented(listOf(0 to "Всегда", 1 to "По расписанию", 2 to "Выключено"), mode,
                            { mode = it }, Modifier.fillMaxWidth(), equalWidth = true)
                    }
                    item {
                        EqualHeightCards(listOf(true, false), minWidth = 144.dp) { start, modifier ->
                            TimeField(if (start) "Время начала" else "Время окончания", if (start) "08:00" else "22:30", modifier) { mode = 1 }
                        }
                    }
                }
            }
        }
    }
}
