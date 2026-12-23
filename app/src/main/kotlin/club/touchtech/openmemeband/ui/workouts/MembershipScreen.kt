package club.touchtech.openmemeband.ui.workouts

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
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
import club.touchtech.openmemeband.health.GymVisit
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.addGymTerm
import club.touchtech.openmemeband.health.addNewGymTerm
import club.touchtech.openmemeband.health.gymMembershipData
import club.touchtech.openmemeband.health.gymPriceKopecks
import club.touchtech.openmemeband.health.recordGymVisit
import club.touchtech.openmemeband.health.saveGymTariff
import club.touchtech.openmemeband.health.undoGymVisit
import club.touchtech.openmemeband.ui.components.EqualHeightCards
import club.touchtech.openmemeband.ui.components.InfoChip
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
private fun countLabel(tariff: GymTariff): String = tariff.visits?.let { stringResource(R.string.membership_count, it) }
    ?: stringResource(R.string.membership_unlimited)

@Composable
private fun tariffLabel(tariff: GymTariff): String = stringResource(R.string.membership_tariff_summary, countLabel(tariff), price(tariff), tariff.days)

@Composable
private fun status(term: GymTerm, today: LocalDate): String = when (term.status(today)) {
    GymTermStatus.ACTIVE -> stringResource(R.string.membership_until, date(term.end))
    GymTermStatus.UPCOMING -> stringResource(R.string.membership_starts, date(term.start))
    GymTermStatus.EXHAUSTED -> stringResource(R.string.membership_exhausted)
    GymTermStatus.EXPIRED -> stringResource(R.string.membership_expired, date(term.end))
}

@Composable
private fun membershipRange(term: GymTerm): String = stringResource(R.string.membership_period_range, date(term.start), date(term.end))

@Composable
private fun MembershipHeadline(term: GymTerm, today: LocalDate, compact: Boolean = false) {
    Text(term.tariff.gym, style = Omb.text.cardTitle, color = Omb.colors.text)
    Text(term.tariff.name, style = Omb.text.rowSub, color = Omb.colors.textSecondary)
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
    if (term.status(today) == GymTermStatus.ACTIVE) {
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

private enum class MembershipPage { OVERVIEW, PAST, TARIFFS, VISITS }

private sealed interface MembershipForm {
    data class Choose(val term: GymTerm?, val date: LocalDate) : MembershipForm
    data class NewConditions(val term: GymTerm?, val date: LocalDate, val draft: GymTariff? = null) : MembershipForm
    data class Purchase(val term: GymTerm?, val tariff: GymTariff, val date: LocalDate) : MembershipForm
    data class EditTariff(val tariff: GymTariff) : MembershipForm
    data class VisitDate(val termId: Long, val date: LocalDate) : MembershipForm
    data class Undo(val visitId: Long) : MembershipForm
}

@Composable
internal fun GymMembershipScreen() {
    val context = LocalContext.current
    val store = remember { HealthStore.get(context) }
    var retry by remember { mutableStateOf(0) }
    val read = membershipData(store, retry)
    val state = read.data
    val navigator = nav
    val scope = rememberCoroutineScope()
    val today = LocalDate.now()
    var page by remember { mutableStateOf(MembershipPage.OVERVIEW) }
    var previousPage by remember { mutableStateOf(MembershipPage.OVERVIEW) }
    var selectedTerm by remember { mutableStateOf<Long?>(null) }
    var form by remember { mutableStateOf<MembershipForm?>(null) }
    var pickDate by remember { mutableStateOf(false) }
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
    fun dismiss() {
        if (!busy) { form = null; pickDate = false; error = false }
    }
    fun back() {
        if (!busy) {
            error = false
            if (page == MembershipPage.VISITS) page = previousPage
            else if (page != MembershipPage.OVERVIEW) page = MembershipPage.OVERVIEW
            else navigator.back()
        }
    }
    fun visitPage(term: GymTerm) {
        previousPage = page
        selectedTerm = term.id
        page = MembershipPage.VISITS
    }
    fun startPurchase(term: GymTerm? = null) {
        if (busy || state == null) return
        error = false
        val start = term?.renewalStart(today) ?: today
        val options = state.tariffs.filter { term == null || gymKey(it.gym) == gymKey(term.tariff.gym) }
        val same = term?.let { old -> options.firstOrNull { it.id == old.tariff.id } }
        form = when {
            same != null -> MembershipForm.Purchase(term, same, start)
            options.isNotEmpty() -> MembershipForm.Choose(term, start)
            else -> MembershipForm.NewConditions(term, start, term?.tariff?.copy(id = 0))
        }
    }
    BackHandler(enabled = page != MembershipPage.OVERVIEW || busy) { back() }
    val title = stringResource(when (page) {
        MembershipPage.OVERVIEW -> R.string.membership_title
        MembershipPage.PAST -> R.string.membership_past
        MembershipPage.TARIFFS -> R.string.membership_tariffs
        MembershipPage.VISITS -> R.string.membership_visits_title
    })
    // A previous page's list position never scrolls a new screen past its primary content.
    androidx.compose.runtime.key(page, selectedTerm.takeIf { page == MembershipPage.VISITS }) {
        PushedScreen(title, onBack = ::back) {
            if (read.failed) item {
                Text(stringResource(R.string.membership_load_failed), color = Omb.colors.error, style = Omb.text.rowSub)
                PillButton(stringResource(R.string.gym_reload), { retry++ }, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
            } else if (state == null) item { Text(stringResource(R.string.nutrition_loading), style = Omb.text.rowSub, color = Omb.colors.textSecondary) }
            if (state != null) {
                val sections = membershipSections(state.terms, today)
                when (page) {
                    MembershipPage.OVERVIEW -> {
                        if (sections.active.isNotEmpty()) item { SectionTitle(stringResource(R.string.membership_active)) }
                        for (term in sections.active) item(key = "active_${term.id}") {
                            ActiveMembershipCard(term, state.visits, today, busy,
                                allowRenewal = !membershipHasRenewal(term, state.terms, today),
                                onVisit = { write({ store.recordGymVisit(term.id, today) }) },
                                onHistory = { visitPage(term) }, onRenew = { startPurchase(term) })
                        }
                        if (sections.active.isEmpty() && sections.upcoming.isEmpty() && sections.readyToRenew.isEmpty()) item {
                            DetailCard {
                                CardHeader(stringResource(R.string.membership_no_active))
                                Text(stringResource(R.string.membership_empty), style = Omb.text.body, color = Omb.colors.textSecondary)
                                PillButton(stringResource(R.string.membership_add), { startPurchase() }, Modifier.fillMaxWidth(),
                                    icon = R.drawable.ic_add, large = true, enabled = !busy)
                            }
                        }
                        if (sections.upcoming.isNotEmpty()) item { SectionTitle(stringResource(R.string.membership_upcoming)) }
                        for (term in sections.upcoming) item(key = "future_${term.id}") {
                            DetailCard {
                                CardHeader(term.tariff.gym)
                                Text(term.tariff.name, style = Omb.text.rowTitle)
                                Text(status(term, today), style = Omb.text.rowTitle, color = Omb.colors.primary)
                                Text(stringResource(R.string.membership_future_details, countLabel(term.tariff), date(term.end), price(term.tariff)),
                                    style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                            }
                        }
                        if (sections.readyToRenew.isNotEmpty()) item { SectionTitle(stringResource(R.string.membership_ended)) }
                        for (term in sections.readyToRenew) item(key = "ended_${term.id}") {
                            DetailCard {
                                CardHeader(term.tariff.gym)
                                Text(term.tariff.name, style = Omb.text.rowTitle)
                                Text(status(term, today), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                                if (membershipVisited(term, state.visits, today)) Text(stringResource(R.string.membership_today_recorded),
                                    style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                                PillButton(stringResource(R.string.membership_renew), { startPurchase(term) }, Modifier.fillMaxWidth(), enabled = !busy)
                                PillButton(stringResource(R.string.membership_visits_title), { visitPage(term) }, Modifier.fillMaxWidth(), style = PillStyle.TONAL, enabled = !busy)
                            }
                        }
                        if (state.terms.isNotEmpty()) item {
                            PillButton(stringResource(R.string.membership_add), { startPurchase() }, Modifier.fillMaxWidth(),
                                icon = R.drawable.ic_add, style = PillStyle.TONAL, enabled = !busy)
                        }
                        item {
                            RowGroup {
                                if (sections.past.isNotEmpty()) row {
                                    NavRow(stringResource(R.string.membership_past), stringResource(R.string.membership_records, sections.past.size),
                                        icon = R.drawable.ic_history, enabled = !busy) { page = MembershipPage.PAST }
                                }
                                row {
                                    NavRow(stringResource(R.string.membership_tariffs), icon = R.drawable.ic_event_note,
                                        enabled = !busy) { page = MembershipPage.TARIFFS }
                                }
                            }
                        }
                    }
                    MembershipPage.PAST -> {
                        if (sections.past.isEmpty()) item {
                            Text(stringResource(R.string.membership_no_past), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                        } else item {
                            RowGroup {
                                for (term in sections.past) row {
                                    NavRow("${term.tariff.gym} · ${term.tariff.name}", status(term, today) + "\n" + membershipRange(term),
                                        icon = R.drawable.ic_history, enabled = !busy) { visitPage(term) }
                                }
                            }
                        }
                    }
                    MembershipPage.TARIFFS -> {
                        if (state.tariffs.isNotEmpty()) item {
                            RowGroup {
                                for (tariff in state.tariffs) row {
                                    NavRow("${tariff.gym} · ${tariff.name}", tariffLabel(tariff), icon = R.drawable.ic_edit, enabled = !busy) {
                                        error = false
                                        form = MembershipForm.EditTariff(tariff)
                                    }
                                }
                            }
                        }
                        item {
                            PillButton(stringResource(R.string.membership_new_tariff), {
                                error = false
                                form = MembershipForm.EditTariff(GymTariff(0, "—", "—", 12, 0, 30))
                            }, Modifier.fillMaxWidth(), icon = R.drawable.ic_add, enabled = !busy)
                        }
                    }
                    MembershipPage.VISITS -> {
                        val term = state.terms.firstOrNull { it.id == selectedTerm }
                        if (term != null) {
                            val logs = state.visits.filter { it.termId == term.id }
                            val latest = latestUnloggedMembershipDay(term, logs, today)
                            item {
                                DetailCard {
                                    MembershipHeadline(term, today, compact = true)
                                    Text(stringResource(R.string.membership_price_display, price(term.tariff)), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                                    if (latest != null) PillButton(stringResource(R.string.membership_visit_other), {
                                        error = false
                                        form = MembershipForm.VisitDate(term.id, latest)
                                    }, Modifier.fillMaxWidth(), icon = R.drawable.ic_calendar_today, enabled = !busy)
                                    if (term in sections.readyToRenew) PillButton(stringResource(R.string.membership_renew), { startPurchase(term) },
                                        Modifier.fillMaxWidth(), style = PillStyle.TONAL, enabled = !busy)
                                }
                            }
                            item { SectionTitle(stringResource(R.string.membership_history, logs.count { !it.voided })) }
                            if (logs.isEmpty()) item {
                                Text(stringResource(R.string.membership_no_visits), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                            } else for ((month, monthLogs) in logs.groupBy { java.time.YearMonth.from(it.day) }) {
                                // Keep the visit history lazy; corrected rows may make a month
                                // longer, so each group is bounded as well.
                                for ((index, group) in monthLogs.chunked(30).withIndex()) item(key = "visit_${month}_$index") {
                                    RowGroup {
                                        for (log in group) row {
                                            ListRow(date(log.day), stringResource(if (log.voided) R.string.membership_undone else R.string.membership_visit_recorded), trailing = {
                                                if (!log.voided) PillButton(stringResource(R.string.membership_undo), {
                                                    error = false
                                                    form = MembershipForm.Undo(log.id)
                                                }, style = PillStyle.TEXT, enabled = !busy)
                                            })
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (error && form == null) item { Text(stringResource(R.string.membership_error), color = Omb.colors.error, style = Omb.text.rowSub) }
        }
    }

    when (val current = form) {
        is MembershipForm.Choose -> OmbSheet(::dismiss) {
            Text(stringResource(if (current.term == null) R.string.membership_add else R.string.membership_renew), style = Omb.text.sheetTitle)
            val options = state?.tariffs.orEmpty().filter { current.term == null || gymKey(it.gym) == gymKey(current.term.tariff.gym) }
            PillButton(stringResource(R.string.membership_other_conditions), {
                form = MembershipForm.NewConditions(current.term, current.date, current.term?.tariff?.copy(id = 0))
            }, Modifier.fillMaxWidth(), style = PillStyle.TONAL, enabled = !busy)
            if (options.isNotEmpty()) {
                Text(stringResource(R.string.membership_saved_conditions), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                RowGroup {
                    for (tariff in options) row {
                        NavRow("${tariff.gym} · ${tariff.name}", tariffLabel(tariff), enabled = !busy) {
                            form = MembershipForm.Purchase(current.term, tariff, current.date)
                        }
                    }
                }
            }
        }
        is MembershipForm.NewConditions -> TariffEditor(
            current.draft ?: GymTariff(0, "—", "—", 12, 0, 30), busy, error, ::dismiss,
            newMembership = true, fixedGym = current.term?.tariff?.gym,
        ) { updated -> form = MembershipForm.Purchase(current.term, updated, current.date) }
        is MembershipForm.Purchase -> {
            val tariff = current.tariff
            OmbSheet(::dismiss) {
                Text(stringResource(if (current.term == null) R.string.membership_record_purchase else R.string.membership_renew), style = Omb.text.sheetTitle)
                RowGroup {
                    row {
                        NavRow("${tariff.gym} · ${tariff.name}", tariffLabel(tariff), icon = R.drawable.ic_edit, enabled = !busy) {
                            form = if (tariff.id == 0L) MembershipForm.NewConditions(current.term, current.date, tariff)
                            else MembershipForm.Choose(current.term, current.date)
                        }
                    }
                    row { ListRow(stringResource(R.string.membership_start_date), date(current.date), enabled = !busy, onClick = { pickDate = true }) }
                    row {
                        ListRow(stringResource(R.string.membership_end_date), date(current.date.plusDays(tariff.days.toLong() - 1)))
                    }
                }
                Text(stringResource(R.string.membership_purchase_hint), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                PillButton(stringResource(R.string.membership_confirm), {
                    write({
                        if (tariff.id == 0L) store.addNewGymTerm(tariff, current.date) else store.addGymTerm(tariff.id, current.date)
                    }) {
                        form = null
                        page = MembershipPage.OVERVIEW
                    }
                }, Modifier.fillMaxWidth(), enabled = !busy, large = true)
                if (error) Text(stringResource(R.string.membership_error), color = Omb.colors.error, style = Omb.text.rowSub)
            }
            if (pickDate) PickDateDialog(current.date, { chosen -> form = current.copy(date = chosen) }, { pickDate = false })
        }
        is MembershipForm.EditTariff -> TariffEditor(current.tariff, busy, error, ::dismiss) { updated ->
            write({ store.saveGymTariff(updated) }) { form = null }
        }
        is MembershipForm.VisitDate -> {
            val term = state?.terms?.firstOrNull { it.id == current.termId }
            val last = term?.let { minOf(today, it.end) }
            if (term != null && last != null && last >= term.start) {
                PickDateDialog(current.date, { chosen ->
                    if (term.canVisit(chosen) && !membershipVisited(term, state?.visits.orEmpty(), chosen)) write({ store.recordGymVisit(term.id, chosen) })
                    else error = true
                }, { form = null }, earliest = term.start, latest = last)
            }
        }
        is MembershipForm.Undo -> OmbSheet(::dismiss) {
            Text(stringResource(R.string.membership_undo_hint), style = Omb.text.body)
            PillButton(stringResource(R.string.membership_undo), {
                write({ check(store.undoGymVisit(current.visitId)) }) { form = null }
            }, Modifier.fillMaxWidth(), enabled = !busy)
            if (error) Text(stringResource(R.string.membership_error), color = Omb.colors.error, style = Omb.text.rowSub)
        }
        null -> Unit
    }
}

@Composable
private fun ActiveMembershipCard(term: GymTerm, logs: List<GymVisit>, today: LocalDate, busy: Boolean,
    allowRenewal: Boolean, onVisit: () -> Unit, onHistory: () -> Unit, onRenew: () -> Unit) {
    DetailCard {
        MembershipHeadline(term, today)
        if (allowRenewal && membershipRenewSoon(term, today)) InfoChip(
            stringResource(R.string.membership_renew_soon), container = Omb.colors.sunContainer, content = Omb.colors.onSunContainer,
        )
        if (membershipVisited(term, logs, today)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(painterResource(R.drawable.ic_check_circle), null, tint = Omb.colors.primary)
                Text(stringResource(R.string.membership_today_recorded), style = Omb.text.rowTitle, color = Omb.colors.text)
            }
        } else PillButton(stringResource(R.string.membership_visit_today), onVisit, Modifier.fillMaxWidth(), icon = R.drawable.ic_check_circle,
            enabled = !busy && term.canVisit(today), large = true)
        EqualHeightCards(if (allowRenewal) listOf(false, true) else listOf(false), minWidth = 112.dp) { renewal, modifier ->
            PillButton(stringResource(if (renewal) R.string.membership_renew_short else R.string.membership_visits_title),
                if (renewal) onRenew else onHistory, modifier, style = PillStyle.TONAL, enabled = !busy)
        }
    }
}

@Composable
private fun TariffEditor(t: GymTariff, busy: Boolean, error: Boolean, dismiss: () -> Unit,
    newMembership: Boolean = false, fixedGym: String? = null, save: (GymTariff) -> Unit) {
    val empty = t.id == 0L && t.gym == "—" && t.name == "—"
    var gym by remember(t) { mutableStateOf(fixedGym ?: if (empty) "" else t.gym) }
    var name by remember(t) { mutableStateOf(if (empty) "" else t.name) }
    var visits by remember(t) { mutableStateOf(t.visits?.toString().orEmpty()) }
    var unlimited by remember(t) { mutableStateOf(t.visits == null) }
    var amount by remember(t) { mutableStateOf(if (empty) "" else price(t)) }
    var days by remember(t) { mutableStateOf(t.days.toString()) }
    val parsed = runCatching {
        GymTariff(t.id, gym.trim(), name.trim(), if (unlimited) null else requireNotNull(visits.toIntOrNull()),
            requireNotNull(gymPriceKopecks(amount)), requireNotNull(days.toIntOrNull()))
    }.getOrNull()
    OmbSheet(dismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(when {
                newMembership && fixedGym != null -> R.string.membership_renew_conditions
                newMembership -> R.string.membership_add
                t.id == 0L -> R.string.membership_new_tariff
                else -> R.string.membership_edit_tariff
            }), style = Omb.text.sheetTitle)
            if (fixedGym == null) NutritionField(stringResource(R.string.membership_gym), gym, onChange = { gym = it.take(100) })
            else Text(fixedGym, style = Omb.text.cardTitle)
            NutritionField(stringResource(if (newMembership) R.string.membership_name else R.string.membership_tariff_name),
                name, onChange = { name = it.take(100) })
            RowGroup { row { SwitchListRow(stringResource(R.string.membership_unlimited), checked = unlimited, onChange = { unlimited = it }) } }
            if (!unlimited) NutritionField(stringResource(R.string.membership_visit_count), visits, keyboard = KeyboardType.Number, onChange = { visits = it })
            NutritionField(stringResource(R.string.membership_price), amount, decimal = true, onChange = { amount = it })
            NutritionField(stringResource(R.string.membership_days), days, keyboard = KeyboardType.Number, onChange = { days = it })
            if (!newMembership && t.id != 0L) Text(stringResource(R.string.membership_tariff_edit_hint), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            if (error) Text(stringResource(R.string.membership_error), color = Omb.colors.error)
            PillButton(stringResource(if (newMembership) R.string.membership_next else R.string.membership_confirm), { parsed?.let(save) },
                Modifier.fillMaxWidth(), enabled = parsed != null && !busy, large = true)
        }
    }
}
