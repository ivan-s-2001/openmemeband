package club.touchtech.openmemeband.ui.recap

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import club.touchtech.openmemeband.BuildConfig
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.recap
import club.touchtech.openmemeband.recap.RecapCard
import club.touchtech.openmemeband.recap.RecapFormat
import club.touchtech.openmemeband.recap.RecapPeriod
import club.touchtech.openmemeband.recap.RecapSection
import club.touchtech.openmemeband.recap.RecapSnapshot
import club.touchtech.openmemeband.recap.recapWindow
import club.touchtech.openmemeband.ui.components.EqualHeightCards
import club.touchtech.openmemeband.ui.components.NavRow
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.PushedScreen
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.Segmented
import club.touchtech.openmemeband.ui.components.SwitchListRow
import club.touchtech.openmemeband.ui.components.TileCard
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.DetailCard
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun RecapEntry(date: LocalDate) {
    val n = nav
    RowGroup {
        row {
            NavRow(stringResource(R.string.recap_title), stringResource(R.string.recap_entry_subtitle),
                icon = R.drawable.ic_star, iconContainer = Omb.colors.violetContainer, iconContent = Omb.colors.onVioletContainer) {
                n.push(Route.Recap(date))
            }
        }
    }
}

@Composable
private fun periodLabel(period: RecapPeriod) = stringResource(when (period) {
    RecapPeriod.DAY -> R.string.recap_day
    RecapPeriod.WEEK -> R.string.recap_week
    RecapPeriod.MONTH -> R.string.recap_month
    RecapPeriod.YEAR -> R.string.recap_year
})

@Composable
private fun sectionPalette(section: RecapSection): RecapPalette {
    val c = Omb.colors
    val accent = when (section) {
        RecapSection.OVERVIEW -> c.primaryContainer to c.onPrimaryContainer
        RecapSection.NUTRITION -> c.peachContainer to c.onPeachContainer
        RecapSection.TRAINING -> c.violetContainer to c.onVioletContainer
        RecapSection.ACTIVITY -> c.mintContainer to c.onMintContainer
        RecapSection.BODY -> c.sunContainer to c.onSunContainer
    }
    return RecapPalette(c.surface.toArgb(), c.surfaceContainer.toArgb(), c.text.toArgb(), c.textSecondary.toArgb(),
        accent.first.toArgb(), accent.second.toArgb())
}

@Composable
private fun RecapPresentation(card: RecapCard, date: String) {
    val palette = sectionPalette(card.section)
    val c = Omb.colors
    DetailCard {
        TileCard(androidx.compose.ui.graphics.Color(palette.accent), modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(card.title, style = Omb.text.cardTitle, color = androidx.compose.ui.graphics.Color(palette.onAccent))
            Text(date, style = Omb.text.rowSub, color = androidx.compose.ui.graphics.Color(palette.onAccent))
            Text(card.hero.value, style = Omb.text.figureXL, color = androidx.compose.ui.graphics.Color(palette.onAccent))
            Text(card.hero.label, style = Omb.text.rowTitle, color = androidx.compose.ui.graphics.Color(palette.onAccent))
        }
        if (card.stats.isNotEmpty()) EqualHeightCards(card.stats, maxColumns = 2, minWidth = 136.dp) { stat, modifier ->
            TileCard(c.surface, modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stat.value, style = Omb.text.figureM, color = c.text)
                Text(stat.label, style = Omb.text.rowSub, color = c.textSecondary)
            }
        }
    }
}

@Composable
private fun RecapPagerControls(pager: PagerState, count: Int, enabled: Boolean = true) {
    if (count < 2) return
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        IconButton(onClick = { scope.launch { pager.animateScrollToPage((pager.currentPage - 1).coerceAtLeast(0)) } }, enabled = enabled && pager.currentPage > 0) {
            Icon(painterResource(R.drawable.ic_chevron_left), stringResource(R.string.recap_previous_card))
        }
        Text(stringResource(R.string.recap_card_index, pager.currentPage + 1, count), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        IconButton(onClick = { scope.launch { pager.animateScrollToPage((pager.currentPage + 1).coerceAtMost(count - 1)) } }, enabled = enabled && pager.currentPage < count - 1) {
            Icon(painterResource(R.drawable.ic_chevron_right), stringResource(R.string.recap_next_card))
        }
    }
}

@Composable
fun RecapScreen(initialDate: LocalDate) {
    val n = nav
    val context = LocalContext.current
    val store = remember(context) { HealthStore.get(context.applicationContext) }
    val revision by store.changes.collectAsStateWithLifecycle()
    var anchor by rememberSaveable { mutableStateOf(initialDate.toString()) }
    var period by rememberSaveable { mutableStateOf(RecapPeriod.DAY) }
    var today by remember { mutableStateOf(LocalDate.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            today = LocalDate.now()
        }
    }
    val window = recapWindow(period, LocalDate.parse(anchor), today)
    var snapshot by remember(window) { mutableStateOf<RecapSnapshot?>(null) }
    var failed by remember(window) { mutableStateOf(false) }
    var refresh by remember { mutableStateOf(0) }
    var sharing by rememberSaveable(window.start, period) { mutableStateOf<RecapSection?>(null) }

    LaunchedEffect(window, revision, refresh) {
        delay(150)
        try {
            snapshot = withContext(Dispatchers.IO) { store.recap(window, !BuildConfig.NUTRITION_ONLY) }
            failed = false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    val data = snapshot
    val cards = remember(data, context) { data?.let { recapCards(context, it, true, true) }.orEmpty() }
    val date = recapDateLabel(context, window)
    PushedScreen(stringResource(R.string.recap_title), onBack = { n.back() }) {
        item(key = "recap_period") {
            Segmented(RecapPeriod.entries.map { it to periodLabel(it) }, period, { period = it }, Modifier.fillMaxWidth(), equalWidth = true, scrollWhenNarrow = true)
        }
        item(key = "recap_date") {
            RowGroup {
                row {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { anchor = window.previous().start.toString() }) {
                            Icon(painterResource(R.drawable.ic_chevron_left), stringResource(R.string.recap_previous_period))
                        }
                        Text(date, Modifier.weight(1f), style = Omb.text.rowTitle, color = Omb.colors.text, textAlign = TextAlign.Center)
                        IconButton(onClick = { anchor = window.next().start.toString() }, enabled = window.hasNext) {
                            Icon(painterResource(R.drawable.ic_chevron_right), stringResource(R.string.recap_next_period))
                        }
                    }
                }
            }
        }
        if (failed) item {
            DetailCard {
                Text(stringResource(R.string.recap_error), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                PillButton(stringResource(R.string.recap_retry), { refresh++ }, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
            }
        } else if (data == null) item {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Omb.colors.primary)
            }
        } else if (cards.isEmpty()) item {
            DetailCard { Text(stringResource(R.string.recap_empty), style = Omb.text.body, color = Omb.colors.textSecondary) }
        } else item(key = "recap_cards") {
            key(window.start, period, cards.size) {
                val pager = rememberPagerState { cards.size }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HorizontalPager(pager, Modifier.fillMaxWidth(), pageSpacing = 8.dp, verticalAlignment = Alignment.Top) { page ->
                        RecapPresentation(cards[page], date)
                    }
                    RecapPagerControls(pager, cards.size)
                    PillButton(stringResource(R.string.recap_share), { sharing = cards[pager.currentPage.coerceIn(cards.indices)].section },
                        Modifier.fillMaxWidth(), large = true, icon = R.drawable.ic_ios_share)
                }
            }
        }
    }
    if (sharing != null && data != null && cards.isNotEmpty() && !failed) {
        RecapShareSheet(data, date, checkNotNull(sharing), { sharing = null })
    }
}

@Composable
private fun RecapShareSheet(snapshot: RecapSnapshot, date: String, initial: RecapSection, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var format by rememberSaveable { mutableStateOf(RecapFormat.STORY) }
    var includeBody by rememberSaveable { mutableStateOf(false) }
    var includeNutritionAmounts by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val cards = remember(snapshot, includeBody, includeNutritionAmounts, context) {
        recapCards(context, snapshot, includeBody, includeNutritionAmounts)
    }
    val brand = recapBrand(context)
    val shareDate = periodLabel(snapshot.window.period) + " · " + date
    val palettes = RecapSection.entries.associateWith { sectionPalette(it) }
    var selected by rememberSaveable { mutableStateOf(initial) }
    val sections = cards.map { it.section }
    val pager = key(sections) {
        rememberPagerState(initialPage = cards.indexOfFirst { it.section == selected }.coerceAtLeast(0)) { cards.size }
    }
    LaunchedEffect(pager.currentPage, sections) {
        cards.getOrNull(pager.currentPage)?.let { selected = it.section }
    }
    fun share(all: Boolean) {
        if (busy) return
        busy = true
        failed = false
        val page = pager.currentPage
        scope.launch {
            try {
                shareRecap(context, cards, shareDate, brand, format, palettes, all, page)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            } finally { busy = false }
        }
    }
    OmbSheet(onDismiss = { if (!busy) close() }) {
        Text(stringResource(R.string.recap_share), style = Omb.text.sheetTitle, color = Omb.colors.text)
        Segmented(listOf(RecapFormat.STORY to stringResource(R.string.recap_story), RecapFormat.POST to stringResource(R.string.recap_post)),
            format, { if (!busy) format = it }, Modifier.fillMaxWidth(), equalWidth = true)
        if (snapshot.weight.isNotEmpty() || snapshot.nutrition.isNotEmpty()) RowGroup {
            if (snapshot.weight.isNotEmpty()) row {
                SwitchListRow(stringResource(R.string.recap_include_weight), checked = includeBody, enabled = !busy, onChange = { includeBody = it })
            }
            if (snapshot.nutrition.isNotEmpty()) row {
                SwitchListRow(stringResource(R.string.recap_include_kcal), checked = includeNutritionAmounts, enabled = !busy, onChange = { includeNutritionAmounts = it })
            }
        }
        if (cards.isNotEmpty()) {
            HorizontalPager(pager, Modifier.fillMaxWidth(), pageSpacing = 8.dp, userScrollEnabled = !busy) { index ->
                val card = cards[index]
                var previewFailed by remember(card, format) { mutableStateOf(false) }
                val bitmap by produceState<Bitmap?>(null, card, format, shareDate, palettes, index, cards.size, brand) {
                    value = null
                    previewFailed = false
                    try {
                        value = withContext(Dispatchers.Default) { renderRecapCard(context, card, shareDate, brand, index, cards.size, format, palettes.getValue(card.section), true) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) { previewFailed = true }
                }
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Box(Modifier.widthIn(max = 288.dp).fillMaxWidth().aspectRatio(format.width.toFloat() / format.height).clip(OmbShapes.inner),
                        contentAlignment = Alignment.Center) {
                        val image = bitmap
                        if (image != null) Image(image.asImageBitmap(), card.title, Modifier.fillMaxWidth())
                        else if (previewFailed) Text(stringResource(R.string.recap_share_error), style = Omb.text.rowSub, color = Omb.colors.error)
                        else CircularProgressIndicator(color = Omb.colors.primary)
                    }
                }
            }
            RecapPagerControls(pager, cards.size, enabled = !busy)
            if (failed) Text(stringResource(R.string.recap_share_error), style = Omb.text.rowSub, color = Omb.colors.error)
            PillButton(stringResource(R.string.recap_share_card), { share(false) }, Modifier.fillMaxWidth(), large = true,
                icon = R.drawable.ic_ios_share, enabled = !busy)
            if (cards.size > 1) PillButton(stringResource(R.string.recap_share_all, cards.size), { share(true) }, Modifier.fillMaxWidth(),
                style = PillStyle.TONAL, enabled = !busy)
        }
    }
}
