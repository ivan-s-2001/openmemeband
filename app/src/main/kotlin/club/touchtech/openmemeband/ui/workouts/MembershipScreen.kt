package club.touchtech.openmemeband.ui.workouts

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.health.GymMembershipData
import club.touchtech.openmemeband.health.GymTariff
import club.touchtech.openmemeband.health.GymTerm
import club.touchtech.openmemeband.health.GymTermStatus
import club.touchtech.openmemeband.health.GymVisit
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.MembershipPurchase
import club.touchtech.openmemeband.health.gymMembershipData
import club.touchtech.openmemeband.health.gymPriceKopecks
import club.touchtech.openmemeband.health.recordGymVisit
import club.touchtech.openmemeband.health.removeUnusedMembership
import club.touchtech.openmemeband.health.saveMembership
import club.touchtech.openmemeband.health.undoGymVisit
import club.touchtech.openmemeband.ui.components.InfoChip
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.NavRow
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.PushedScreen
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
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
private fun status(term: GymTerm, today: LocalDate): String = when (term.status(today)) {
    GymTermStatus.ACTIVE -> if (term.hasEnd) stringResource(R.string.membership_until, date(term.end)) else stringResource(R.string.membership_until_used)
    GymTermStatus.UPCOMING -> stringResource(R.string.membership_starts, date(term.start))
    GymTermStatus.EXHAUSTED -> stringResource(R.string.membership_exhausted)
    GymTermStatus.EXPIRED -> stringResource(R.string.membership_expired, date(term.end))
}

@Composable
private fun membershipRange(term: GymTerm): String = if (term.hasEnd) stringResource(R.string.membership_period_range, date(term.start), date(term.end)) else stringResource(R.string.membership_since, date(term.start))

@Composable
private fun MembershipHeadline(term: GymTerm, today: LocalDate, compact: Boolean = false) {
    Text(term.tariff.gym, style = Omb.text.cardTitle, color = Omb.colors.text)
    if (term.tariff.name != term.tariff.gym) Text(term.tariff.name, style = Omb.text.rowSub, color = Omb.colors.textSecondary)
    val limit = term.tariff.visits
    if (limit != null) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(if (term.status(today) == GymTermStatus.EXPIRED) R.string.membership_unused_label else R.string.membership_remaining_label),
                style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            Text(stringResource(R.string.membership_remaining_out_of, term.remaining ?: 0, limit),
                style = if (compact) Omb.text.figureM else Omb.text.figureL, color = Omb.colors.primary)
            Track(membershipRemainingFraction(term, today), Omb.colors.primaryContainer, Omb.colors.primary, 7.dp)
        }
    } else {
        Text(stringResource(R.string.membership_unlimited), style = Omb.text.figureM, color = Omb.colors.primary)
        Text(stringResource(R.string.membership_used_count, term.used), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        Track(membershipRemainingFraction(term, today), Omb.colors.primaryContainer, Omb.colors.primary, 7.dp)
    }
    Text(membershipRange(term), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
    if (term.status(today) == GymTermStatus.ACTIVE && term.hasEnd) {
        Text(stringResource(R.string.membership_remaining_days, remainingMembershipDays(term, today)), style = Omb.text.rowTitle, color = Omb.colors.text)
    } else Text(status(term, today), style = Omb.text.rowTitle, color = Omb.colors.text)
}

/** Compact route into memberships, never a second tariff/visit-management screen. */
@Composable
internal fun MembershipSummary() {
    val context = LocalContext.current
    val store = remember(context) { HealthStore.get(context) }
    val read = membershipData(store)
    val today = LocalDate.now()
    val nav = nav
    val teaser = read.data?.let { membershipTeaser(it.terms, today) }
    val c = Omb.colors
    val title = when (teaser?.status) {
        GymTermStatus.ACTIVE -> teaser.remainingVisits?.let { stringResource(R.string.membership_remaining, it) }
            ?: stringResource(R.string.membership_unlimited)
        GymTermStatus.EXHAUSTED -> stringResource(R.string.membership_exhausted)
        GymTermStatus.EXPIRED, GymTermStatus.UPCOMING, null -> stringResource(R.string.membership_title)
    }
    val subtitle = if (teaser == null) stringResource(when {
        read.failed -> R.string.membership_load_failed
        read.data == null -> R.string.nutrition_loading
        else -> R.string.membership_empty
    }) else listOfNotNull(
        // Name the club if there are several active terms; keep a single pass concise.
        teaser.term.tariff.gym.takeIf { teaser.activeCount > 1 }
            ?: stringResource(R.string.membership_summary_label).takeIf { teaser.status == GymTermStatus.ACTIVE || teaser.status == GymTermStatus.EXHAUSTED },
        status(teaser.term, today).takeUnless { teaser.status == GymTermStatus.EXHAUSTED },
        stringResource(R.string.membership_active_count, teaser.activeCount).takeIf { teaser.activeCount > 1 },
        stringResource(R.string.membership_summary_renewed).takeIf { teaser.status == GymTermStatus.ACTIVE && teaser.renewalRecorded && membershipRenewSoon(teaser.term, today) },
        stringResource(R.string.membership_renew_soon).takeIf { teaser.renewSoon },
        stringResource(R.string.membership_renew_short).takeIf { teaser.status == GymTermStatus.EXHAUSTED || teaser.status == GymTermStatus.EXPIRED },
    ).joinToString(" · ")
    val warning = teaser?.renewSoon == true || teaser?.status in setOf(GymTermStatus.EXHAUSTED, GymTermStatus.EXPIRED)
    RowGroup {
        row {
            NavRow(title, subtitle, icon = R.drawable.ic_credit_card,
                iconContainer = if (warning) c.sunContainer else c.primaryContainer,
                iconContent = if (warning) c.onSunContainer else c.onPrimaryContainer) { nav.push(Route.GymMembership) }
        }
    }
}

private sealed interface MembershipForm {
    data class Edit(val term: GymTerm? = null, val renew: Boolean = false) : MembershipForm
    data class Visit(val term: GymTerm, val day: LocalDate) : MembershipForm
    data class Undo(val visit: GymVisit) : MembershipForm
    data class Delete(val term: GymTerm) : MembershipForm
}

@Composable
internal fun GymMembershipScreen() {
    val context = LocalContext.current
    val store = remember(context) { HealthStore.get(context) }
    var retry by remember { mutableStateOf(0) }
    val read = membershipData(store, retry)
    val today = LocalDate.now()
    val navigator = nav
    val scope = rememberCoroutineScope()
    var selectedTerm by remember { mutableStateOf<Long?>(null) }
    var history by remember { mutableStateOf(false) }
    var form by remember { mutableStateOf<MembershipForm?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    fun write(work: () -> Unit, done: () -> Unit = {}) {
        if (busy) return
        busy = true
        error = false
        scope.launch {
            try {
                withContext(Dispatchers.IO) { work() }
                done()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = true
            } finally { busy = false }
        }
    }
    fun dismiss() { if (!busy) { form = null; error = false } }
    fun show(next: MembershipForm) { if (!busy) { error = false; form = next } }
    fun back() {
        if (!busy) {
            error = false
            if (selectedTerm != null) selectedTerm = null
            else if (history) history = false
            else navigator.back()
        }
    }
    BackHandler(enabled = history || selectedTerm != null || busy) { back() }
    val state = read.data
    val sections = state?.let { membershipSections(it.terms, today) }
    val primary = sections?.primary
    val shown = if (selectedTerm != null) state?.terms?.firstOrNull { it.id == selectedTerm } else if (!history) primary else null
    androidx.compose.runtime.key(history, selectedTerm) {
        PushedScreen(stringResource(if (history && selectedTerm == null) R.string.membership_past else R.string.membership_title), onBack = ::back) {
            if (read.failed) item {
                Text(stringResource(R.string.membership_load_failed), color = Omb.colors.error, style = Omb.text.rowSub)
                PillButton(stringResource(R.string.gym_reload), { retry++ }, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
            } else if (state == null) item { Text(stringResource(R.string.nutrition_loading), style = Omb.text.rowSub, color = Omb.colors.textSecondary) }
            if (state != null) {
                if (history && selectedTerm == null) {
                    if (state.terms.isEmpty()) item { Text(stringResource(R.string.membership_no_past), style = Omb.text.rowSub) }
                    else item {
                        RowGroup {
                            for (term in state.terms) row {
                                NavRow(term.tariff.gym, status(term, today) + "\n" + membershipRange(term),
                                    icon = R.drawable.ic_history, enabled = !busy) { selectedTerm = term.id }
                            }
                        }
                    }
                } else if (shown != null) {
                    val term = shown
                    val logs = state.visits.filter { it.termId == term.id }
                    val latest = latestUnloggedMembershipDay(term, logs, today)
                    val hasRenewal = membershipHasRenewal(term, state.terms, today)
                    item {
                        DetailCard {
                            MembershipHeadline(term, today)
                            if (term.tariff.priceKopecks > 0) Text(stringResource(R.string.membership_price_display, price(term.tariff)), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                            if (membershipRenewSoon(term, today) && !hasRenewal) InfoChip(stringResource(R.string.membership_renew_soon),
                                container = Omb.colors.sunContainer, content = Omb.colors.onSunContainer)
                            if (membershipVisited(term, logs, today)) Text(stringResource(R.string.membership_today_recorded),
                                style = Omb.text.rowTitle, color = Omb.colors.text)
                            else if (term.canVisit(today))
                                PillButton(stringResource(R.string.membership_visit_today), { write({ store.recordGymVisit(term.id, today) }) },
                                    Modifier.fillMaxWidth(), large = true, enabled = !busy, icon = R.drawable.ic_check_circle)
                            if (!hasRenewal && term.status(today) != GymTermStatus.UPCOMING &&
                                (term.hasEnd || term.remaining == 0))
                                PillButton(stringResource(R.string.membership_renew), { show(MembershipForm.Edit(term, renew = true)) },
                                    Modifier.fillMaxWidth(), style = PillStyle.TONAL, enabled = !busy)
                            RowGroup {
                                row { NavRow(stringResource(R.string.membership_edit_direct), icon = R.drawable.ic_edit, enabled = !busy) { show(MembershipForm.Edit(term)) } }
                                if (latest != null) row { NavRow(stringResource(R.string.membership_visit_other), icon = R.drawable.ic_calendar_today, enabled = !busy) { show(MembershipForm.Visit(term, latest)) } }
                                if (logs.isEmpty()) row { NavRow(stringResource(R.string.membership_delete_direct), enabled = !busy) { show(MembershipForm.Delete(term)) } }
                            }
                        }
                    }
                    item { SectionTitle(stringResource(R.string.membership_history, logs.count { !it.voided })) }
                    if (logs.isEmpty()) item { Text(stringResource(R.string.membership_no_visits), style = Omb.text.rowSub, color = Omb.colors.textSecondary) }
                    else for ((index, group) in logs.chunked(30).withIndex()) item(key = "visit_$index") {
                        RowGroup {
                            for (log in group) row {
                                ListRow(date(log.day), stringResource(if (log.voided) R.string.membership_undone else R.string.membership_visit_recorded), trailing = {
                                    if (!log.voided) PillButton(stringResource(R.string.membership_undo), { show(MembershipForm.Undo(log)) },
                                        style = PillStyle.TEXT, enabled = !busy)
                                })
                            }
                        }
                    }
                } else item {
                    DetailCard {
                        CardHeader(stringResource(R.string.membership_no_active))
                        PillButton(stringResource(R.string.membership_add), { show(MembershipForm.Edit()) }, Modifier.fillMaxWidth(),
                            icon = R.drawable.ic_add, large = true, enabled = !busy)
                    }
                }
                if (!history && selectedTerm == null && state.terms.size > 1) item {
                    RowGroup {
                        row {
                            NavRow(stringResource(R.string.membership_past), stringResource(R.string.membership_records, state.terms.size),
                                icon = R.drawable.ic_history, enabled = !busy) { history = true }
                        }
                    }
                }
            }
            if (error && form == null) item { Text(stringResource(R.string.membership_error), color = Omb.colors.error, style = Omb.text.rowSub) }
        }
    }
    when (val current = form) {
        is MembershipForm.Edit -> MembershipEditor(current.term, current.renew, busy, error, ::dismiss) { purchase ->
            write({ store.saveMembership(purchase, current.term?.id?.takeUnless { current.renew }) }) {
                form = null
                if (current.renew) { selectedTerm = null; history = false }
            }
        }
        is MembershipForm.Visit -> PickDateDialog(current.day, { chosen ->
            if (current.term.canVisit(chosen) && !membershipVisited(current.term, state?.visits.orEmpty(), chosen)) {
                write({ store.recordGymVisit(current.term.id, chosen) }) { form = null }
            } else error = true
        }, ::dismiss, earliest = current.term.start, latest = minOf(today, current.term.end))
        is MembershipForm.Undo -> OmbSheet(::dismiss) {
            Text(stringResource(R.string.membership_undo_hint), style = Omb.text.body)
            PillButton(stringResource(R.string.membership_undo), { write({ check(store.undoGymVisit(current.visit.id)) }) { form = null } },
                Modifier.fillMaxWidth(), enabled = !busy)
            if (error) Text(stringResource(R.string.membership_error), color = Omb.colors.error, style = Omb.text.rowSub)
        }
        is MembershipForm.Delete -> OmbSheet(::dismiss) {
            Text(stringResource(R.string.membership_delete_confirm), style = Omb.text.sheetTitle)
            club.touchtech.openmemeband.ui.components.DeleteButton(stringResource(R.string.membership_delete_direct), {
                write({ store.removeUnusedMembership(current.term.id) }) { form = null; selectedTerm = null }
            }, Modifier.fillMaxWidth(), confirmed = true, enabled = !busy)
            if (error) Text(stringResource(R.string.membership_error), color = Omb.colors.error, style = Omb.text.rowSub)
            PillButton(stringResource(R.string.gym_cancel), ::dismiss, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
        }
        null -> Unit
    }
}

@Composable
private fun MembershipEditor(term: GymTerm?, renew: Boolean, busy: Boolean, error: Boolean, dismiss: () -> Unit, save: (MembershipPurchase) -> Unit) {
    val defaultName = stringResource(R.string.membership_title)
    var name by remember(term, renew, defaultName) { mutableStateOf(term?.tariff?.gym ?: defaultName) }
    var visits by remember(term, renew) { mutableStateOf(term?.tariff?.visits?.toString().orEmpty()) }
    var days by remember(term, renew) { mutableStateOf(term?.takeIf { it.hasEnd }?.tariff?.days?.toString().orEmpty()) }
    var amount by remember(term, renew) { mutableStateOf(term?.tariff?.takeIf { it.priceKopecks > 0 }?.let(::price).orEmpty()) }
    var start by remember(term, renew) { mutableStateOf(if (renew) term?.renewalStart(LocalDate.now()) ?: LocalDate.now() else term?.start ?: LocalDate.now()) }
    var choosing by remember { mutableStateOf(false) }
    val purchase = runCatching {
        MembershipPurchase(name.trim(), visits.takeUnless { it.isBlank() }?.let { requireNotNull(it.toIntOrNull()) },
            days.takeUnless { it.isBlank() }?.let { requireNotNull(it.toIntOrNull()) },
            amount.takeUnless { it.isBlank() }?.let { requireNotNull(gymPriceKopecks(it)) }, start)
    }.getOrNull()
    OmbSheet(dismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(when { renew -> R.string.membership_renew; term != null -> R.string.membership_edit_direct; else -> R.string.membership_add }), style = Omb.text.sheetTitle)
            NutritionField(stringResource(R.string.membership_name), name, onChange = { name = it.take(100) })
            NutritionField(stringResource(R.string.membership_optional_count), visits, keyboard = KeyboardType.Number, onChange = { visits = it.take(5) })
            NutritionField(stringResource(R.string.membership_optional_days), days, keyboard = KeyboardType.Number, onChange = { days = it.take(4) })
            NutritionField(stringResource(R.string.membership_optional_price), amount, decimal = true, onChange = { amount = it })
            RowGroup {
                row { ListRow(stringResource(R.string.membership_start_date), date(start), enabled = !busy, onClick = { choosing = true }) }
                purchase?.takeIf { it.days != null }?.let { row { ListRow(stringResource(R.string.membership_end_date), date(it.end)) } }
            }
            Text(stringResource(R.string.membership_limit_hint), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            if (error) Text(stringResource(R.string.membership_error), color = Omb.colors.error)
            PillButton(stringResource(R.string.membership_confirm), { purchase?.let(save) }, Modifier.fillMaxWidth(),
                enabled = purchase != null && !busy, large = true)
        }
    }
    if (choosing) PickDateDialog(start, { start = it }, { choosing = false })
}
