package club.touchtech.openmemeband.ui.workouts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.health.GymMembershipData
import club.touchtech.openmemeband.health.GymTariff
import club.touchtech.openmemeband.health.GymTerm
import club.touchtech.openmemeband.health.GymTermStatus
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.addGymTerm
import club.touchtech.openmemeband.health.gymMembershipData
import club.touchtech.openmemeband.health.gymPriceKopecks
import club.touchtech.openmemeband.health.recordGymVisit
import club.touchtech.openmemeband.health.saveGymTariff
import club.touchtech.openmemeband.health.undoGymVisit
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.NavRow
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.PushedScreen
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.components.SwitchListRow
import club.touchtech.openmemeband.ui.lists.PickDateDialog
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.nutrition.NutritionField
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.CardHeader
import club.touchtech.openmemeband.ui.today.DetailCard
import club.touchtech.openmemeband.ui.today.Track
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun membershipData(store: HealthStore, retry: Int = 0): MembershipRead {
    val data by produceState(MembershipRead(null, false), store, retry) {
        store.changes.collect {
            value = try {
                MembershipRead(withContext(Dispatchers.IO) { store.gymMembershipData() }, false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                MembershipRead(null, true)
            }
        }
    }
    return data
}
private data class MembershipRead(val data: GymMembershipData?, val failed: Boolean)
private fun date(day: LocalDate): String = day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
private fun price(tariff: GymTariff): String = BigDecimal.valueOf(tariff.priceKopecks, 2).stripTrailingZeros().toPlainString()

@Composable
private fun remaining(term: GymTerm): String = term.remaining?.let { stringResource(R.string.membership_remaining, it) }
    ?: stringResource(R.string.membership_unlimited)

@Composable
private fun status(term: GymTerm, today: LocalDate): String = when (term.status(today)) {
    GymTermStatus.ACTIVE -> stringResource(R.string.membership_until, date(term.end))
    GymTermStatus.UPCOMING -> stringResource(R.string.membership_starts, date(term.start))
    GymTermStatus.EXHAUSTED -> stringResource(R.string.membership_exhausted)
    GymTermStatus.EXPIRED -> stringResource(R.string.membership_expired, date(term.end))
}

@Composable
internal fun MembershipSummary() {
    val context = LocalContext.current
    val store = remember { HealthStore.get(context) }
    val read = membershipData(store)
    val data = read.data
    val today = LocalDate.now()
    val nav = nav
    val term = data?.terms?.firstOrNull { it.status(today) == GymTermStatus.ACTIVE }
        ?: data?.terms?.firstOrNull()
    if (term == null) RowGroup {
        row {
            NavRow(stringResource(R.string.membership_title), stringResource(when {
                read.failed -> R.string.membership_load_failed
                data == null -> R.string.nutrition_loading
                else -> R.string.membership_empty
            }), icon = R.drawable.ic_nav_workouts) { nav.push(Route.GymMembership) }
        }
    } else DetailCard(Modifier.clickable(role = Role.Button) { nav.push(Route.GymMembership) }) {
        CardHeader(stringResource(R.string.membership_title)) {
            Icon(painterResource(R.drawable.ic_chevron_right), null, tint = Omb.colors.primary)
        }
        Text(term.tariff.gym + " · " + term.tariff.name, style = Omb.text.rowTitle, color = Omb.colors.text)
        Text(remaining(term), style = Omb.text.figureM, color = Omb.colors.primary)
        term.tariff.visits?.let { limit ->
            Track((term.remaining ?: 0) / limit.toFloat(), Omb.colors.primaryContainer, Omb.colors.primary, 7.dp)
        }
        Text(status(term, today), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        if (term.status(today) == GymTermStatus.ACTIVE &&
            ((term.remaining ?: Int.MAX_VALUE) <= 2 || ChronoUnit.DAYS.between(today, term.end) <= 7)) {
            Text(stringResource(R.string.membership_renew_soon), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        }
    }
}

@Composable
internal fun GymMembershipScreen() {
    val context = LocalContext.current
    val store = remember { HealthStore.get(context) }
    var retry by remember { mutableStateOf(0) }
    val read = membershipData(store, retry)
    val state = read.data
    val nav = nav
    val scope = rememberCoroutineScope()
    val today = LocalDate.now()
    var edit by remember { mutableStateOf<GymTariff?>(null) }
    var chooseTariff by remember { mutableStateOf(false) }
    var renew by remember { mutableStateOf<GymTerm?>(null) }
    var purchase by remember { mutableStateOf<GymTariff?>(null) }
    var purchaseDate by remember { mutableStateOf(today) }
    var visit by remember { mutableStateOf<GymTerm?>(null) }
    var confirmUndo by remember { mutableStateOf<Long?>(null) }
    var expandedHistory by remember { mutableStateOf<Long?>(null) }
    var pickDate by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    fun write(work: () -> Unit, done: () -> Unit = {}) {
        if (busy) return
        busy = true; error = false
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { work() } }
            busy = false; error = result.isFailure
            if (result.isSuccess) done()
        }
    }
    PushedScreen(stringResource(R.string.membership_title), onBack = { nav.back() }) {
        if (read.failed) item {
            Text(stringResource(R.string.membership_load_failed), color = Omb.colors.error, style = Omb.text.rowSub)
            PillButton(stringResource(R.string.gym_reload), { retry++ }, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
        } else if (state == null) item { Text(stringResource(R.string.nutrition_loading), style = Omb.text.rowSub, color = Omb.colors.textSecondary) }
        if (state != null) {
            if (state.tariffs.isNotEmpty()) item {
                PillButton(stringResource(R.string.membership_record_purchase), {
                    renew = null; chooseTariff = true
                }, Modifier.fillMaxWidth(), enabled = !busy)
            }
            if (state.terms.isNotEmpty()) item { SectionTitle(stringResource(R.string.membership_terms)) }
            for (term in state.terms) {
                val logs = state.visits.filter { it.termId == term.id }
                item(key = "term_${term.id}") {
                    val todayLogged = state.visits.any { it.termId == term.id && it.day == today && !it.voided }
                    RowGroup {
                        row { ListRow("${term.tariff.gym} · ${term.tariff.name}", status(term, today)) }
                        row { ListRow(remaining(term), stringResource(R.string.membership_term, date(term.start), date(term.end), price(term.tariff))) }
                        if (term.status(today) == GymTermStatus.ACTIVE) row {
                            if (todayLogged) ListRow(stringResource(R.string.membership_today_recorded))
                            else PillButton(stringResource(R.string.membership_visit_today), { write({ store.recordGymVisit(term.id, today) }) },
                                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                enabled = !busy, icon = R.drawable.ic_check_circle, style = PillStyle.TONAL)
                        }
                        if (term.start <= today && (term.remaining == null || requireNotNull(term.remaining) > 0)) row {
                            ListRow(stringResource(R.string.membership_backdate), onClick = { visit = term })
                        }
                        row {
                            ListRow(stringResource(R.string.membership_renew), onClick = { renew = term; chooseTariff = true })
                        }
                        if (logs.isNotEmpty()) row {
                            NavRow(stringResource(R.string.membership_history, logs.size)) {
                                expandedHistory = if (expandedHistory == term.id) null else term.id
                            }
                        }
                    }
                }
                if (expandedHistory == term.id) for (log in logs) item(key = "visit_${log.id}") {
                    RowGroup {
                        row {
                            ListRow(date(log.day), stringResource(if (log.voided) R.string.membership_undone else R.string.membership_visit_recorded), trailing = {
                                if (!log.voided) PillButton(stringResource(R.string.membership_undo), { confirmUndo = log.id }, style = PillStyle.TEXT)
                            })
                        }
                    }
                }
            }
            item { SectionTitle(stringResource(R.string.membership_tariffs)) }
            item {
                RowGroup {
                    for (tariff in state.tariffs) row {
                        ListRow("${tariff.gym} · ${tariff.name}", stringResource(R.string.membership_tariff_summary,
                            tariff.visits?.toString() ?: stringResource(R.string.membership_unlimited), price(tariff), tariff.days),
                            onClick = { edit = tariff })
                    }
                    row {
                        ListRow(stringResource(R.string.membership_new_tariff), onClick = { edit = GymTariff(0, "—", "—", 12, 0, 30) })
                    }
                }
            }
        }
        if (error) item { Text(stringResource(R.string.membership_error), color = Omb.colors.error, style = Omb.text.rowSub) }
    }
    if (chooseTariff) OmbSheet({ chooseTariff = false }) {
        Text(stringResource(R.string.membership_choose_tariff), style = Omb.text.sheetTitle)
        val options = state?.tariffs.orEmpty()
        if (options.isNotEmpty()) RowGroup {
            for (tariff in options) row {
                ListRow("${tariff.gym} · ${tariff.name}", stringResource(R.string.membership_tariff_summary,
                    tariff.visits?.toString() ?: stringResource(R.string.membership_unlimited), price(tariff), tariff.days),
                    onClick = {
                        purchaseDate = renew?.renewalStart(today) ?: today
                        purchase = tariff; chooseTariff = false
                    })
            }
        }
        PillButton(stringResource(R.string.membership_new_tariff), { chooseTariff = false; edit = GymTariff(0, "—", "—", 12, 0, 30) },
            Modifier.fillMaxWidth(), style = PillStyle.TONAL)
    }
    purchase?.let { tariff ->
        OmbSheet({ if (!busy) purchase = null }) {
            Text(stringResource(R.string.membership_record_purchase), style = Omb.text.sheetTitle)
            Text("${tariff.gym} · ${tariff.name}", style = Omb.text.cardTitle)
            Text(stringResource(R.string.membership_term, date(purchaseDate), date(purchaseDate.plusDays(tariff.days.toLong() - 1)), price(tariff)), style = Omb.text.rowSub)
            RowGroup { row { ListRow(stringResource(R.string.membership_start_date), date(purchaseDate), onClick = { pickDate = true }) } }
            Text(stringResource(R.string.membership_purchase_hint), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            PillButton(stringResource(R.string.membership_confirm), { write({ store.addGymTerm(tariff.id, purchaseDate) }) { purchase = null } },
                Modifier.fillMaxWidth(), enabled = !busy)
            if (error) Text(stringResource(R.string.membership_error), color = Omb.colors.error)
        }
        if (pickDate) PickDateDialog(purchaseDate, { purchaseDate = it }, { pickDate = false })
    }
    edit?.let { tariff ->
        TariffEditor(tariff, busy, error, { if (!busy) edit = null }) { updated ->
            write({ store.saveGymTariff(updated) }) { edit = null }
        }
    }
    visit?.let { term ->
        val last = minOf(today, term.end)
        if (last >= term.start) PickDateDialog(last, { day ->
            write({ store.recordGymVisit(term.id, day) })
        }, { visit = null }, earliest = term.start, latest = last)
    }
    confirmUndo?.let { id ->
        OmbSheet({ confirmUndo = null }) {
            Text(stringResource(R.string.membership_undo_hint), style = Omb.text.body)
            PillButton(stringResource(R.string.membership_undo), {
                write({ check(store.undoGymVisit(id)) }) { confirmUndo = null }
            }, Modifier.fillMaxWidth(), enabled = !busy)
        }
    }
}

@Composable
private fun TariffEditor(t: GymTariff, busy: Boolean, error: Boolean, dismiss: () -> Unit, save: (GymTariff) -> Unit) {
    var gym by remember(t.id) { mutableStateOf(if (t.id == 0L) "" else t.gym) }
    var name by remember(t.id) { mutableStateOf(if (t.id == 0L) "" else t.name) }
    var visits by remember(t.id) { mutableStateOf(t.visits?.toString().orEmpty()) }
    var unlimited by remember(t.id) { mutableStateOf(t.visits == null) }
    var amount by remember(t.id) { mutableStateOf(if (t.id == 0L) "" else price(t)) }
    var days by remember(t.id) { mutableStateOf(t.days.toString()) }
    val parsed = runCatching {
        GymTariff(t.id, gym.trim(), name.trim(), if (unlimited) null else requireNotNull(visits.toIntOrNull()),
            requireNotNull(gymPriceKopecks(amount)), requireNotNull(days.toIntOrNull()))
    }.getOrNull()
    OmbSheet(dismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(if (t.id == 0L) R.string.membership_new_tariff else R.string.membership_edit_tariff), style = Omb.text.sheetTitle)
            NutritionField(stringResource(R.string.membership_gym), gym, onChange = { gym = it.take(100) })
            NutritionField(stringResource(R.string.membership_tariff_name), name, onChange = { name = it.take(100) })
            RowGroup { row { SwitchListRow(stringResource(R.string.membership_unlimited), checked = unlimited, onChange = { unlimited = it }) } }
            if (!unlimited) NutritionField(stringResource(R.string.membership_visit_count), visits, keyboard = KeyboardType.Number, onChange = { visits = it })
            NutritionField(stringResource(R.string.membership_price), amount, decimal = true, onChange = { amount = it })
            NutritionField(stringResource(R.string.membership_days), days, keyboard = KeyboardType.Number, onChange = { days = it })
            Text(stringResource(R.string.membership_tariff_edit_hint), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            if (error) Text(stringResource(R.string.membership_error), color = Omb.colors.error)
            PillButton(stringResource(R.string.membership_confirm), { parsed?.let(save) }, Modifier.fillMaxWidth(), enabled = parsed != null && !busy)
        }
    }
}
