package com.folio.app.ui

import android.appwidget.AppWidgetManager
import android.app.Activity
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.folio.app.BuildConfig
import com.folio.app.market.*
import com.folio.app.ui.theme.FolioTheme
import com.folio.app.widget.FolioWidgetReceiver
import com.folio.app.widget.WidgetConfig
import com.folio.app.widget.WidgetLayout
import com.folio.app.widget.WidgetPresentation
import com.folio.app.widget.moveSymbol
import com.folio.app.widget.presentWidget
import com.folio.app.widget.PinResultReceiver
import com.folio.app.widget.refreshIcon
import com.folio.app.widget.sparkline
import com.folio.app.widget.tradingDot
import com.folio.app.widget.tradingDotColor
import com.folio.app.widget.widgetColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val graphite = Color(0xff1b2923)
private val detailSidePadding = 16.dp
private const val DETAIL_PLOT = "detail-plot"
private const val LATEST_RELEASE_URL = "https://github.com/anod/folio/releases/latest"

@Composable
fun FolioApp(requestedSymbol: Pair<String, Long>? = null, providedStore: Store? = null) {
    val context = LocalContext.current
    val store = remember(context, providedStore) { providedStore ?: Store.get(context) }
    val entries by store.entries.collectAsState()
    val scope = rememberCoroutineScope()
    var screen by remember { mutableStateOf(if (entries.isEmpty()) "Welcome" else "Watchlist") }
    var detail by remember { mutableStateOf("") }
    var theme by remember { mutableStateOf(store.getString("appTheme", "System")) }
    var size by remember { mutableStateOf("Compact") }
    var palette by remember { mutableStateOf("System") }
    var opacity by remember { mutableFloatStateOf(100f) }
    var chosen by remember { mutableStateOf<List<String>?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var pinMessage by remember(screen) { mutableStateOf("") }
    var refreshMessage by remember(screen) { mutableStateOf("") }
    var settingsMessage by remember(screen) { mutableStateOf("") }
    var interval by remember { mutableStateOf(store.getString("interval", "15")) }
    var reordering by remember { mutableStateOf(false) }
    val selectedSymbols = chosen ?: entries.map { it.symbol }
    val config = WidgetConfig(selectedSymbols, palette, opacity.toInt())
    LaunchedEffect(requestedSymbol) {
        requestedSymbol?.first?.let { detail = it; screen = "Detail" }
    }
    BackHandler(enabled = screen in listOf("Detail", "Add")) { screen = "Watchlist" }
    val scroll = key(screen) { rememberScrollState() }
    val darkTheme = when (theme) {
        "Dark" -> true
        "Light" -> false
        else -> androidx.compose.foundation.isSystemInDarkTheme()
    }
    SideEffect {
        (context as? Activity)?.window?.let { window ->
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }
    FolioTheme(darkTheme = darkTheme) {
        Scaffold(
            bottomBar = {
                if (screen != "Welcome") {
                    FolioNavigation(if (screen in listOf("Detail", "Add")) "Watchlist" else screen) { screen = it }
                }
            }
        ) { padding ->
            if (screen == "Detail") {
                BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
                    val wide = maxWidth - detailSidePadding * 2 >= 560.dp * LocalDensity.current.fontScale
                    DetailLayout(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = detailSidePadding, vertical = 12.dp)) {
                        StockDetail(detail, entries.find { it.symbol == detail }, store, wide, onBack = { screen = "Watchlist" })
                    }
                }
                return@Scaffold
            }
            Column(Modifier.fillMaxSize().padding(padding).verticalScroll(scroll).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (screen) {
                    "Welcome" -> {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Eyebrow("MEET FOLIO")
                        }
                        WelcomeIllustration()
                        Title("Follow the market.\nKeep your calm.")
                        Text("Your favorite stocks, beautifully at home. No account. No noise. Just perspective.")
                        WelcomeFeature("Widgets that feel like yours")
                        WelcomeFeature("Clear prices. Honest timestamps.")
                        Button(onClick = { screen = "Add" }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) { Text("Choose your first stock") }
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            TextButton(onClick = { screen = "Widgets" }) { Text("Explore the widget preview") }
                        }
                    }
                    "Watchlist" -> {
                        Eyebrow("YOUR WATCHLIST")
                        Title("A little clarity.")
                        Text("Your shortlist. Not the whole market.")
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                            shape = RoundedCornerShape(20.dp)) {
                            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Eyebrow("YOUR WATCHLIST")
                                Text("${entries.size} ${if (entries.size == 1) "stock" else "stocks"}. Your perspective.",
                                    style = MaterialTheme.typography.titleLarge)
                                Text("Saved prices, not guaranteed real time.", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Following", Modifier.align(Alignment.CenterVertically), fontWeight = FontWeight.Medium)
                            TextButton(onClick = { reordering = !reordering }) { Text(if (reordering) "Done" else "Reorder") }
                        }
                        TextButton(onClick = { screen = "Data" }) { Text("Review refresh times and values →") }
                        if (entries.isEmpty()) Text("No stocks yet. Add an exact symbol to get started.")
                        entries.forEach { e ->
                            Column(Modifier.fillMaxWidth().clickable { detail = e.symbol; screen = "Detail" }.padding(vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(34.dp).background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(10.dp)),
                                        contentAlignment = Alignment.Center) {
                                        Text(e.symbol.take(1), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            QuoteTradingDot(e.quote)
                                            Text(e.symbol, fontWeight = FontWeight.Bold)
                                        }
                                        Text(e.quote?.name ?: "No saved quote", style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    e.quote?.let { q -> Box(Modifier.width(42.dp)) { Chart(q.points, changeColor(q)) } }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(e.quote?.let { "${number(it.price)} ${it.currency ?: ""}" } ?: "Unavailable",
                                            fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
                                        e.quote?.let { Text(changeText(it), color = changeColor(it), style = MaterialTheme.typography.bodySmall) }
                                    }
                                }
                                e.quote?.let { q ->
                                    Text("Stock price: ${compactDateTime(q.quoteTime)}", style = MaterialTheme.typography.bodySmall)
                                    Text("Refreshed: ${compactDateTime(q.fetchedAt)}", style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (q.previousCloseFallback)
                                        Text("Previous close, not a current trade", style = MaterialTheme.typography.bodySmall)
                                }
                                if (e.outcome != null && e.outcome != "Success")
                                    Text(e.outcome, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                if (reordering) Row {
                                    TextButton(onClick = { scope.launch { store.move(e.symbol, -1) } }) { Text("Move up") }
                                    TextButton(onClick = { scope.launch { store.move(e.symbol, 1) } }) { Text("Move down") }
                                    TextButton(onClick = { scope.launch { store.remove(e.symbol); updateWidgets(context) } }) { Text("Remove") }
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                        OutlinedButton(onClick = { screen = "Add" }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) { Text("+ Follow a stock") }
                    }
                    "Widgets" -> {
                        Eyebrow("YOUR HOME SCREEN, YOUR WAY")
                        Title("Make it yours.")
                        Text("Preview saved values here. Place a widget anywhere.")
                        WidgetDesigner(entries, config, size, onSizeChange = { size = it }, onConfigChange = {
                            chosen = it.symbols; palette = it.theme; opacity = it.opacity.toFloat()
                        })
                        Button(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), onClick = {
                            val manager = AppWidgetManager.getInstance(context)
                            if (manager.isRequestPinAppWidgetSupported) {
                                store.putString("draft.config", config.encode())
                                val callback = Intent(context, PinResultReceiver::class.java)
                                    .setData(Uri.parse("folio://pin/${java.util.UUID.randomUUID()}"))
                                    .putExtra("config", config.encode())
                                val pending = PendingIntent.getBroadcast(context, 0, callback,
                                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
                                val requested = manager.requestPinAppWidget(ComponentName(context, FolioWidgetReceiver::class.java), null, pending)
                                pinMessage = if (requested) "Confirm placement in your launcher." else "Your launcher declined the pin request."
                            } else pinMessage = "Your launcher does not support pinning here. Add Folio from the home screen widget picker."
                        }) { Text("Add to home screen ↗") }
                        if (pinMessage.isNotEmpty()) Text(pinMessage)
                    }
                    "Add" -> AddScreen(store, onBack = { screen = "Watchlist" }, onSave = { quote ->
                        scope.launch { store.add(quote); updateWidgets(context); screen = "Watchlist" }
                    })
                    "Data" -> {
                        Eyebrow("DATA, WITH CONTEXT")
                        Title("Nothing hidden.")
                        Text("Your last saved values, easy to review.")
                        Text("Stock price time is when the provider priced the stock. Refresh time is when Folio received it; an old price can have a recent refresh.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                            enabled = !refreshing && entries.isNotEmpty(), onClick = {
                            refreshing = true
                            scope.launch {
                                val result = store.refresh()
                                updateWidgets(context)
                                if (result.retryPending) Refresh.retry(context)
                                refreshMessage = "${result.successes} of ${result.attempted} attempted stocks refreshed · ${result.total - result.attempted} deferred"
                                result.providerRetryAfter?.let { refreshMessage += " · Provider rate limited until ${dateTime(it)}" }
                                refreshing = false
                            }
                        }) { Text(if (refreshing) "Refreshing…" else "↻ Refresh now") }
                        if (refreshMessage.isNotEmpty()) Text(refreshMessage)
                        entries.forEach { e -> ReviewCard(e) }
                        if (entries.isEmpty()) {
                            Text("No saved quotes yet.")
                            Button(onClick = { screen = "Add" }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) { Text("Follow a stock") }
                        }
                    }
                    "Settings" -> {
                        Eyebrow("SMALL DETAILS. YOUR CHOICE.")
                        Title("Set your rhythm.")
                        Text("A companion that respects your battery.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        SettingsHeading("Refresh")
                        SettingsGroup {
                            Text("Background refresh", fontWeight = FontWeight.Medium)
                            Text("Best effort while widgets are active", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            ChoicePills(listOf("15", "30", "60"), interval, { "$it min" }) { option ->
                                interval = option
                                store.putString("interval", option)
                                val ids = AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, FolioWidgetReceiver::class.java))
                                if (ids.isNotEmpty()) Refresh.schedule(context, option.toLong())
                                settingsMessage = "$option-minute preference saved"
                            }
                            HorizontalDivider()
                            Text("Conserves battery outside known sessions", fontWeight = FontWeight.Medium)
                            Text("Uses recent provider session information when available; not an exchange calendar.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (settingsMessage.isNotEmpty()) Text(settingsMessage)
                        SettingsGroup {
                            Text("Android may delay updates to save battery. The interval is a preference, not a guarantee.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        SettingsHeading("Appearance")
                        SettingsGroup {
                            Text("App theme", fontWeight = FontWeight.Medium)
                            ChoicePills(listOf("System", "Light", "Dark"), theme, { it }) { option ->
                                theme = option
                                store.putString("appTheme", option)
                            }
                            HorizontalDivider()
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Show + / − signs")
                                Text("Always on", color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        SettingsHeading("Your data")
                        SettingsGroup {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Market provider"); Text("Yahoo · unofficial", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            HorizontalDivider()
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Accounts"); Text("None", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Text("The provider receives your IP and requested symbols. Prices may be delayed or unavailable.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        SettingsHeading("App updates")
                        SettingsGroup {
                            val uriHandler = LocalUriHandler.current
                            var linkFailed by remember { mutableStateOf(false) }
                            Text("Installed version: ${BuildConfig.VERSION_NAME}", fontWeight = FontWeight.Medium)
                            Text("If a newer version is available, download its APK from GitHub Releases.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            OutlinedButton(onClick = {
                                try {
                                    uriHandler.openUri(LATEST_RELEASE_URL)
                                    linkFailed = false
                                } catch (_: IllegalArgumentException) {
                                    linkFailed = true
                                }
                            }) { Text("View latest release on GitHub") }
                            if (linkFailed) SelectionContainer {
                                Text("Couldn't open GitHub. Copy this link into a browser:\n$LATEST_RELEASE_URL",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WelcomeIllustration() {
    val glow = MaterialTheme.colorScheme.primary.copy(alpha = 0.13f)
    Box(
        Modifier.fillMaxWidth().height(270.dp)
            .background(Brush.radialGradient(listOf(glow, Color.Transparent))),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.offset(x = 12.dp, y = 16.dp).size(width = 190.dp, height = 220.dp)
                .graphicsLayer { rotationZ = -7f }
                .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f), RoundedCornerShape(24.dp)),
        )
        Column(
            Modifier.size(width = 190.dp, height = 220.dp)
                .graphicsLayer { rotationZ = -7f }
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(24.dp)).padding(18.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text("MSFT", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
                Text("Microsoft", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            Column {
                Text("489.93", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineMedium)
                Text("+0.99%", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
            }
            Chart(listOf(1.0, 1.5, 1.3, 2.2, 1.9, 2.8, 2.6, 3.5, 3.1, 4.0, 3.8, 4.6), MaterialTheme.colorScheme.primary)
            Text("Illustrative widget preview", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun WelcomeFeature(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("✓", color = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable private fun Title(text: String) = Text(text, style = MaterialTheme.typography.headlineMedium)
@Composable private fun Eyebrow(text: String) = Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)

@Composable
private fun FolioNavigation(selected: String, onSelect: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(colors.background)) {
        HorizontalDivider(color = colors.outlineVariant)
        Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).selectableGroup().padding(vertical = 5.dp)) {
            listOf("Watchlist", "Widgets", "Data", "Settings").forEach { tab ->
                val active = tab == selected
                Column(
                    Modifier.weight(1f).selectable(selected = active, role = Role.Tab, onClick = { onSelect(tab) })
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.size(32.dp).background(
                            if (active) colors.secondaryContainer else Color.Transparent, RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        CompositionLocalProvider(LocalContentColor provides if (active) colors.onSecondaryContainer else colors.onSurfaceVariant) {
                            NavigationIcon(tab)
                        }
                    }
                    Text(tab, style = MaterialTheme.typography.labelSmall,
                        color = if (active) colors.onBackground else colors.onSurfaceVariant,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }
}

@Composable
private fun BackControl(onClick: () -> Unit) {
    val color = MaterialTheme.colorScheme.onSurface
    Box(
        Modifier.size(48.dp).background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(50))
            .clickable(onClickLabel = "Back to watchlist", onClick = onClick)
            .semantics { contentDescription = "Back to watchlist" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(20.dp)) {
            val stroke = 1.7.dp.toPx()
            drawLine(color, Offset(size.width * .8f, size.height * .5f), Offset(size.width * .2f, size.height * .5f), stroke, cap = StrokeCap.Round)
            drawLine(color, Offset(size.width * .2f, size.height * .5f), Offset(size.width * .5f, size.height * .2f), stroke, cap = StrokeCap.Round)
            drawLine(color, Offset(size.width * .2f, size.height * .5f), Offset(size.width * .5f, size.height * .8f), stroke, cap = StrokeCap.Round)
        }
    }
}

@Composable
private fun DetailLayout(modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier) { children, constraints ->
        // The scroll viewport supplies a minimum height but no maximum. Give only its spare room to the plot.
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val chart = children.singleOrNull { it.layoutId == DETAIL_PLOT }
        val fixed = children.filterNot { it == chart }.associateWith { it.measure(loose) }
        val gap = 8.dp.roundToPx()
        val visibleCount = fixed.values.count { it.height > 0 } + if (chart != null) 1 else 0
        val fixedHeight = fixed.values.sumOf { it.height } + gap * (visibleCount - 1).coerceAtLeast(0)
        val plot = chart?.let {
            val height = (constraints.minHeight - fixedHeight).coerceAtLeast(170.dp.roundToPx())
            it.measure(loose.copy(minHeight = height, maxHeight = height))
        }
        layout(constraints.maxWidth, maxOf(constraints.minHeight, fixedHeight + (plot?.height ?: 0))) {
            var y = 0
            for (child in children) {
                val placeable = fixed[child] ?: checkNotNull(plot)
                placeable.placeRelative(0, y)
                if (placeable.height > 0) y += placeable.height + gap
            }
        }
    }
}

@Composable
private fun StockDetail(symbol: String, entry: Entry?, store: Store, wide: Boolean, onBack: () -> Unit) {
    val quote = entry?.quote
    var range by remember(symbol) { mutableStateOf(ChartRange.DAY) }
    val history = remember(symbol) { mutableStateMapOf<ChartRange, ChartSeries>() }
    var loadingRange by remember(symbol) { mutableStateOf<ChartRange?>(null) }
    var historyError by remember(symbol) { mutableStateOf<String?>(null) }
    var retry by remember(symbol) { mutableIntStateOf(0) }
    LaunchedEffect(symbol, range, retry) {
        val selected = range
        historyError = null
        if (quote != null && selected != ChartRange.DAY && history[selected] == null) {
            loadingRange = selected
            try {
                history[selected] = store.chartHistory(symbol, selected)
            } catch (e: MarketException) {
                historyError = e.message ?: "Chart could not be loaded."
            } finally {
                loadingRange = null
            }
        }
    }
    FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = if (wide) 2 else 1,
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BackControl(onBack)
            Column(Modifier.weight(1f)) {
                quote?.name?.takeUnless { it.equals(symbol, ignoreCase = true) }?.let {
                    Text(it, style = MaterialTheme.typography.titleLarge)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    QuoteTradingDot(quote)
                    Text(listOfNotNull(symbol, quote?.exchange).joinToString(" · "), style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (quote != null) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
                        Text(number(quote.price), style = MaterialTheme.typography.displaySmall)
                        quote.currency?.let { Text(it, Modifier.padding(bottom = 5.dp), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    if (quote.previousCloseFallback) Text("Previous close, not a current trade", style = MaterialTheme.typography.bodySmall)
                    else if (quote.percent != null) Text("${changeText(quote)} · daily", style = MaterialTheme.typography.bodyMedium, color = changeColor(quote))
                }
                val status = when (tradingStatus(quote, rememberNow())) {
                    TradingStatus.ACTIVE -> "Market open"
                    TradingStatus.CLOSED -> "Market closed"
                    TradingStatus.UNKNOWN -> null
                }
                val context = listOfNotNull(status, quote.quoteTime?.let { "Quote: ${exchangeDateTime(it, quote.timezone)}" })
                if (context.isNotEmpty()) Text(context.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                quote.extended?.let { session ->
                    val price = session.points.last()
                    val delta = price - quote.price
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        Text("${session.label} ${number(price)}  ${signed(delta)} (${signed(delta / quote.price * 100)}%)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (delta < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                        Text(exchangeDateTime(session.times.last(), quote.timezone), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    when {
        entry == null -> Text("This stock is no longer in your watchlist.")
        quote == null -> Text("No saved quote is available.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        else -> {
            ChoicePills(ChartRange.entries.map { it.name }, range.name, label = { ChartRange.valueOf(it).label },
                onSelect = { range = ChartRange.valueOf(it) }, scrollable = true, description = { ChartRange.valueOf(it).description })
            val series = if (range == ChartRange.DAY) {
                remember(quote) { quote.intradaySeries() }
            } else history[range]
            val axis = remember(series?.pointTimes, series?.points?.size, series?.timezone) {
                series?.let { chartTimeAxis(it.pointTimes, it.points.size, it.timezone) }
            }
            BoxWithConstraints(Modifier.layoutId(DETAIL_PLOT).fillMaxWidth(), contentAlignment = Alignment.Center) {
                when {
                    series != null && series.points.size > 1 -> {
                        val chartColor = if (range == ChartRange.DAY) changeColor(quote)
                            else if (series.points.last() < series.points.first()) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.primary
                        key(symbol, range, series) {
                            DetailChart(series, axis, chartColor, Modifier.requiredWidth(maxWidth + detailSidePadding * 2).fillMaxHeight(),
                                currency = quote.currency, previousClose = quote.previousClose.takeIf { range == ChartRange.DAY },
                                regularCount = if (range == ChartRange.DAY && quote.extended != null)
                                    series.pointTimes.count { it <= (quote.quoteTime ?: 0L) } else series.points.size)
                        }
                    }
                    historyError != null && range != ChartRange.DAY && loadingRange != range -> {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(checkNotNull(historyError), color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            TextButton(onClick = { retry++ }) { Text("Retry chart") }
                        }
                    }
                    range != ChartRange.DAY -> Text("Loading ${range.label} chart…", style = MaterialTheme.typography.bodySmall)
                    else -> Text("Chart unavailable for this quote.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val axisStyle = MaterialTheme.typography.labelMedium
            val captionHeight = with(LocalDensity.current) { axisStyle.lineHeight.toDp() * 2 + 2.dp }
            Column(Modifier.fillMaxWidth().heightIn(min = captionHeight)) {
                if (axis != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        val labels = if (LocalDensity.current.fontScale > 1.3f) listOf(axis.labels.first(), axis.labels.last()) else axis.labels
                        labels.forEach { label ->
                            Text(label, style = axisStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Text(axis.timezone, style = axisStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (series != null && series.points.size > 1) {
                    Text("No chart times · Refresh in Data", style = axisStyle, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            val metrics = listOfNotNull(
                quote.previousClose?.let { Metric("Previous close", number(it), referenceLine = range == ChartRange.DAY && series != null && series.points.size > 1) },
                quote.open?.let { Metric("Open", number(it)) },
                quote.dayHigh?.let { Metric("Day high", number(it)) },
                quote.dayLow?.let { Metric("Day low", number(it)) },
                when {
                    quote.yearLow != null && quote.yearHigh != null -> Metric("52-week range", "${number(quote.yearLow)} – ${number(quote.yearHigh)}")
                    quote.yearLow != null -> Metric("52-week low", number(quote.yearLow))
                    quote.yearHigh != null -> Metric("52-week high", number(quote.yearHigh))
                    else -> null
                },
            )
            FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = if (wide) 2 else 1,
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (metrics.isNotEmpty()) MetricPanel("REGULAR SESSION", metrics, Modifier.weight(1f))
                FundamentalsPanel(symbol, entry.fundamentals, store, Modifier.weight(1f))
            }
            Text("Yahoo Finance · May be delayed", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    entry?.outcome?.takeUnless { it == "Success" }?.let {
        Text("Refresh failed: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

private data class Metric(val label: String, val value: String, val asOf: String? = null, val referenceLine: Boolean = false)

@Composable
private fun MetricPanel(title: String, metrics: List<Metric>, modifier: Modifier, footer: @Composable () -> Unit = {}) {
    val commonDate = metrics.map { it.asOf }.distinct().singleOrNull()
    Column(modifier.background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(18.dp))
        .padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
        metrics.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { metric ->
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (metric.referenceLine) {
                                val tint = MaterialTheme.colorScheme.onSurfaceVariant
                                Canvas(Modifier.padding(end = 4.dp).size(12.dp, 2.dp)) {
                                    for (i in 0..2) drawLine(tint, Offset(i * size.width / 3, center.y),
                                        Offset((i + .6f) * size.width / 3, center.y), 1.dp.toPx())
                                }
                            }
                            Text(metric.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(metric.value, style = MaterialTheme.typography.titleMedium)
                        if (commonDate == null) metric.asOf?.let { Text("As of $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
        }
        commonDate?.let { Text("As of $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        footer()
    }
}

@Composable
private fun FundamentalsPanel(symbol: String, stats: Fundamentals?, store: Store, modifier: Modifier) {
    var error by remember(symbol) { mutableStateOf<String?>(null) }
    var retry by remember(symbol) { mutableIntStateOf(0) }
    LaunchedEffect(symbol, retry) {
        error = null
        try { store.refreshFundamentals(symbol) }
        catch (e: MarketException) { error = e.message ?: "Statistics unavailable." }
    }
    val metrics = listOfNotNull(
        stats?.marketCap?.let { Metric("Market cap", marketCapText(it), it.asOf) },
        stats?.peRatio?.let { Metric("P/E ratio", number(it.value), it.asOf) },
        stats?.dividendYield?.let { Metric("Dividend yield", "${number(it.value * 100)}%", it.asOf) },
        stats?.quarterlyDividend?.let { Metric("Quarterly dividend / share", listOfNotNull(number(it.value), it.currency).joinToString(" "), it.asOf) },
    )
    if (metrics.isEmpty() && stats != null && error == null) return
    MetricPanel("VALUATION & DIVIDENDS", metrics, modifier) {
        if (error != null) {
            Text(listOfNotNull(if (metrics.isNotEmpty()) "Showing saved statistics." else null, error).joinToString(" "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { retry++ }) { Text("Retry statistics") }
        } else if (stats == null) Text("Loading statistics…", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ChoicePills(options: List<String>, selected: String, label: (String) -> String, scrollable: Boolean = false,
                        description: ((String) -> String)? = null, onSelect: (String) -> Unit) {
    val scrolling = if (scrollable) Modifier.horizontalScroll(rememberScrollState()) else Modifier
    Row(Modifier.fillMaxWidth().then(scrolling).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { option ->
            val active = option == selected
            Box((if (scrollable) Modifier.widthIn(min = 48.dp) else Modifier.weight(1f)).heightIn(min = 48.dp)
                .background(if (active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent, RoundedCornerShape(12.dp))
                .selectable(selected = active, role = Role.RadioButton, onClick = { onSelect(option) }),
                contentAlignment = Alignment.Center) {
                Text(label(option), modifier = if (description == null) Modifier else Modifier.semantics { contentDescription = description(option) },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
            }
        }
    }
}

@Composable
private fun SettingsHeading(text: String) {
    Text(text, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
}

@Composable
private fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(18.dp))
        .padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
fun WidgetDesigner(
    entries: List<Entry>,
    config: WidgetConfig,
    size: String,
    onSizeChange: (String) -> Unit,
    onConfigChange: (WidgetConfig) -> Unit,
) {
    var choosing by remember { mutableStateOf(false) }
    ChoicePills(listOf("Compact", "Wide", "Watchlist"), size, { it }, onSelect = onSizeChange)
    val layout = when (size) { "Watchlist" -> WidgetLayout.WATCHLIST; "Wide" -> WidgetLayout.WIDE; else -> WidgetLayout.COMPACT }
    WidgetPreview(presentWidget(config, entries, layout, rememberNow()), config.theme, config.opacity.toFloat())
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Stocks", style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = { choosing = !choosing }) {
            Text(if (choosing) "Done" else "${config.symbols.firstOrNull() ?: "None"} · Change")
        }
    }
    if (choosing) {
        Text("Choose and order stocks · first is featured", style = MaterialTheme.typography.bodySmall)
        val available = entries.map { it.symbol }
        (config.symbols.filter { it in available } + available.filterNot { it in config.symbols }).forEach { symbol ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = symbol in config.symbols, onCheckedChange = { checked ->
                    onConfigChange(config.copy(symbols = if (checked) config.symbols + symbol else config.symbols - symbol))
                })
                Text(symbol, Modifier.weight(1f))
                TextButton(enabled = symbol in config.symbols, onClick = { onConfigChange(config.copy(symbols = moveSymbol(config.symbols, symbol, -1))) }) { Text("↑") }
                TextButton(enabled = symbol in config.symbols, onClick = { onConfigChange(config.copy(symbols = moveSymbol(config.symbols, symbol, 1))) }) { Text("↓") }
            }
        }
        if (entries.isEmpty()) Text("Follow a stock in Folio first.", style = MaterialTheme.typography.bodySmall)
    }
    HorizontalDivider()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Appearance", style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("System" to widgetColors(LocalContext.current, "System").accent,
                "Graphite" to graphite, "Sage" to Color(0xffe2edcf), "Paper" to Color(0xfff5f3eb)).forEach { (name, color) ->
                Box(Modifier.size(40.dp).clickable { onConfigChange(config.copy(theme = name)) }
                    .semantics { contentDescription = "$name widget theme${if (config.theme == name) ", selected" else ""}" },
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.size(26.dp).border(if (config.theme == name) 2.dp else 0.dp,
                        MaterialTheme.colorScheme.primary, RoundedCornerShape(50)).padding(3.dp)
                        .background(color, RoundedCornerShape(50)))
                }
            }
        }
    }
    HorizontalDivider()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Background opacity: ${config.opacity}%", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Slider(value = config.opacity.toFloat(), onValueChange = { onConfigChange(config.copy(opacity = it.toInt())) },
            valueRange = 35f..100f, modifier = Modifier.width(120.dp))
    }
    Text("Saved data · no network request. Quote is the stock price time; fetched is the last successful refresh. Widget times use your device time zone; full dates are in Data.", style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun AddScreen(store: Store, onBack: () -> Unit, onSave: (Quote) -> Unit) {
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var quote by remember { mutableStateOf<Quote?>(null) }
    var error by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        BackControl(onBack)
        Eyebrow("GROW YOUR SHORTLIST")
    }
    Title("Find your next perspective.")
    Text("Enter an exact stock symbol to preview it.")
    OutlinedTextField(input, onValueChange = { input = it; quote = null; error = "" }, label = { Text("Symbol") }, singleLine = true, enabled = !loading)
    Button(enabled = !loading, onClick = {
        loading = true
        scope.launch {
            try { quote = store.lookup(input); error = "" }
            catch (e: MarketException) { error = e.message ?: "Lookup failed" }
            finally { loading = false }
        }
    }) { Text(if (loading) "Looking up…" else "Look up") }
    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
    quote?.let { q ->
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    QuoteTradingDot(q)
                    Text("${q.symbol} · ${q.name}", fontWeight = FontWeight.Bold)
                }
                Text("${number(q.price)} ${q.currency ?: "Unknown currency"}", style = MaterialTheme.typography.headlineSmall)
                Text("${q.exchange ?: "Unknown exchange"} · ${changeText(q)}")
                if (q.previousCloseFallback) Text("Previous close, not a current trade")
                QuoteTimes(q)
            }
        }
        Button(onClick = { onSave(q) }) { Text("+ Add to watchlist") }
    }
}

@Composable
private fun ReviewCard(e: Entry) {
    OutlinedCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        QuoteTradingDot(e.quote)
                        Text(e.symbol, fontWeight = FontWeight.Bold)
                    }
                    Text(e.quote?.name ?: "No saved value", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                e.quote?.let { Text("${number(it.price)} ${it.currency ?: "Unknown currency"}",
                    fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium) }
            }
            e.quote?.let { q ->
                Text("${changeText(q)} · Previous close ${number(q.previousClose)}",
                    style = MaterialTheme.typography.bodySmall, color = changeColor(q))
                if (q.previousCloseFallback) Text("Previous close fallback, not a current trade")
                QuoteTimes(q)
            }
            Text("Last refresh attempt: ${dateTime(e.attemptedAt)}",
                style = MaterialTheme.typography.bodySmall)
            Text(e.outcome ?: "Not attempted", style = MaterialTheme.typography.bodySmall,
                color = if (e.outcome != null && e.outcome != "Success") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable private fun QuoteTimes(quote: Quote) {
    Text("Stock price time: ${dateTime(quote.quoteTime)}", style = MaterialTheme.typography.bodySmall)
    Text("Last successful refresh: ${dateTime(quote.fetchedAt)}", style = MaterialTheme.typography.bodySmall)
}

@Composable private fun changeColor(quote: Quote): Color =
    if ((quote.change ?: 0.0) < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary

@Composable
private fun rememberNow(): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(30_000)
            value = System.currentTimeMillis()
        }
    }
    return now
}

@Composable
private fun QuoteTradingDot(quote: Quote?) {
    val status = tradingStatus(quote, rememberNow())
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    StatusDot(tradingDotColor(status == TradingStatus.ACTIVE, dark), status, 8.dp, 6.dp)
}

@Composable
private fun StatusDot(color: Color, status: TradingStatus, size: Dp, gap: Dp) {
    Box(Modifier.padding(end = gap).size(size).background(color, CircleShape)
        .semantics { contentDescription = status.description })
}

@Composable private fun NavigationIcon(tab: String) {
    val color = LocalContentColor.current
    Canvas(Modifier.size(20.dp).semantics { contentDescription = tab }) {
        val stroke = 1.6.dp.toPx()
        val step = size.width / 24f
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(color, Offset(x1 * step, y1 * step), Offset(x2 * step, y2 * step), stroke)
        when (tab) {
            "Watchlist" -> {
                line(3f, 4f, 3f, 21f); line(3f, 21f, 22f, 21f)
                line(6f, 16f, 11f, 10f); line(11f, 10f, 16f, 13f); line(16f, 13f, 22f, 5f)
            }
            "Widgets" -> for (x in listOf(3f, 14f)) for (y in listOf(3f, 14f))
                drawRoundRect(color, Offset(x * step, y * step), androidx.compose.ui.geometry.Size(7 * step, 7 * step),
                    androidx.compose.ui.geometry.CornerRadius(1.5f * step), style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
            "Data" -> {
                drawArc(color, 30f, 300f, false, Offset(4 * step, 4 * step), androidx.compose.ui.geometry.Size(16 * step, 16 * step),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
                line(21f, 3f, 21f, 9f); line(21f, 9f, 15f, 9f)
            }
            else -> {
                line(3f, 7f, 21f, 7f); line(3f, 17f, 21f, 17f)
                drawCircle(color, 3 * step, Offset(9 * step, 7 * step))
                drawCircle(color, 3 * step, Offset(16 * step, 17 * step))
            }
        }
    }
}

@Composable
private fun WidgetPreview(presentation: WidgetPresentation, palette: String, opacity: Float) {
    val colors = widgetColors(LocalContext.current, palette)
    val bg = colors.background
    val fg = colors.text
    val muted = colors.muted
    Box(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.secondaryContainer)), RoundedCornerShape(24.dp)).padding(20.dp),
        contentAlignment = Alignment.Center) {
    Column(Modifier.widthIn(max = if (presentation.layout == WidgetLayout.COMPACT) 200.dp else 360.dp)
        .fillMaxWidth().height(if (presentation.layout == WidgetLayout.WATCHLIST) 400.dp else 210.dp)
        .background(bg.copy(alpha = opacity / 100f), RoundedCornerShape(24.dp)).padding(horizontal = 16.dp, vertical = 12.dp)) {
        val row = presentation.rows.firstOrNull()
        Column(Modifier.weight(1f)) {
        if (row == null) {
            Text("Your watchlist", color = fg, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold)
            Text("A little space for your stocks.", color = fg, fontSize = 15.sp, lineHeight = 18.sp)
            Text("Follow a stock in Folio.", color = muted, fontSize = 11.sp, lineHeight = 13.sp)
        }
        else if (presentation.layout == WidgetLayout.WATCHLIST) {
            Text("Your watchlist", color = fg, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold)
            presentation.rows.forEach { item ->
                val accent = if (item.negative) colors.negative else colors.accent
                Row(Modifier.fillMaxWidth().padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StatusDot(colors.tradingDot(item.trading == TradingStatus.ACTIVE), item.trading, 7.dp, 5.dp)
                            Text(item.symbol, color = fg, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(item.name, color = muted, fontSize = 9.sp, lineHeight = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Box(Modifier.width(40.dp)) { WidgetChart(item.points, accent, 24) }
                    Column(Modifier.width(72.dp), horizontalAlignment = Alignment.End) {
                        Text(item.price, color = fg, fontSize = 12.sp, lineHeight = 14.sp, maxLines = 1)
                        Text(item.percentChange, color = accent, fontSize = 9.sp, lineHeight = 11.sp)
                    }
                }
                Text(item.quoteTime, fontSize = 9.sp, lineHeight = 11.sp, color = muted, maxLines = 1)
                Text(item.fetchedAt, fontSize = 9.sp, lineHeight = 11.sp, color = muted, maxLines = 1)
                item.status?.let { Text(it, fontSize = 9.sp, lineHeight = 11.sp, color = muted, maxLines = 1) }
                HorizontalDivider(color = fg.copy(alpha = 0.12f))
            }
        } else {
            if (presentation.layout == WidgetLayout.WIDE) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(colors.tradingDot(row.trading == TradingStatus.ACTIVE), row.trading, 7.dp, 5.dp)
                    Text(row.symbol, fontSize = 12.sp, lineHeight = 14.sp, color = fg, fontWeight = FontWeight.Bold)
                    Text(" / ${row.name}", Modifier.weight(1f), fontSize = 10.sp, lineHeight = 12.sp, color = muted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    row.exchange?.let { Text(it, fontSize = 9.sp, lineHeight = 11.sp, color = muted, maxLines = 1) }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(colors.tradingDot(row.trading == TradingStatus.ACTIVE), row.trading, 7.dp, 5.dp)
                    Text(row.symbol, fontSize = 12.sp, lineHeight = 14.sp, color = fg, fontWeight = FontWeight.Bold)
                }
                Text(row.name, fontSize = 10.sp, lineHeight = 12.sp, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(row.price, fontSize = 28.sp, lineHeight = 32.sp, color = fg, fontWeight = FontWeight.Medium, maxLines = 1)
                        row.currency?.let { Text(" $it", fontSize = 10.sp, lineHeight = 12.sp, color = muted, maxLines = 1) }
                    }
                    Text(row.change, color = if (row.negative) colors.negative else colors.accent, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1)
                }
                if (presentation.layout == WidgetLayout.WIDE && row.points.size > 1)
                    Box(Modifier.width(110.dp)) { WidgetChart(row.points, if (row.negative) colors.negative else colors.accent, 54) }
            }
            if (presentation.layout == WidgetLayout.COMPACT && row.points.size > 1)
                Box(Modifier.fillMaxWidth()) { WidgetChart(row.points, if (row.negative) colors.negative else colors.accent, 39) }
        }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                if (presentation.layout != WidgetLayout.WATCHLIST) row?.let {
                    Text(it.quoteTime, fontSize = 9.sp, lineHeight = 11.sp, color = muted, maxLines = 1)
                    Text(it.fetchedAt, fontSize = 9.sp, lineHeight = 11.sp, color = muted, maxLines = 1)
                    it.status?.let { status -> Text(status, fontSize = 9.sp, lineHeight = 11.sp, color = muted, maxLines = 1) }
                }
            }
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                val color = colors.accent
                Image(remember(color) { refreshIcon(color.toArgb()).asImageBitmap() }, contentDescription = "Refresh preview",
                    modifier = Modifier.size(16.dp))
            }
        }
    }
    }
}

@Composable
private fun WidgetChart(points: List<Double>, color: Color, height: Int) {
    if (points.size < 2) return
    val bitmap = remember(points, color) { sparkline(points, color.toArgb()).asImageBitmap() }
    Image(bitmap, contentDescription = "Intraday price chart", contentScale = ContentScale.FillBounds,
        modifier = Modifier.fillMaxWidth().height(height.dp))
}

@Composable
private fun Chart(points: List<Double>, color: Color, height: Int = 45) {
    if (points.size < 2) return
    Canvas(Modifier.fillMaxWidth().height(height.dp)) {
        val fractions = chartFractions(points)
        fun point(i: Int) = Offset(size.width * i / (points.size - 1), size.height * (1 - fractions[i]))
        for (i in 1 until points.size) drawLine(color, point(i - 1), point(i), strokeWidth = 2.dp.toPx())
    }
}
