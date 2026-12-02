package com.folio.app

import android.appwidget.AppWidgetManager
import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.folio.app.market.MarketDataProvider
import com.folio.app.market.MarketException
import com.folio.app.market.Quote
import com.folio.app.market.ExtendedSession
import com.folio.app.market.Fundamentals
import com.folio.app.market.ReportedFigure
import com.folio.app.market.ChartRange
import com.folio.app.market.ChartSeries
import com.folio.app.market.Store
import com.folio.app.market.dateTime
import com.folio.app.market.exchangeDateTime
import com.folio.app.market.Refresh
import androidx.work.WorkManager
import androidx.core.view.WindowCompat
import java.util.concurrent.TimeUnit
import com.folio.app.ui.FolioApp
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.Assume.assumeTrue
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FixtureScreensTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private companion object {
        val automation by lazy { InstrumentationRegistry.getInstrumentation().uiAutomation }
    }
    private val context = instrumentation.targetContext
    private val preferenceName = "fixture-screen-test"
    private val quote = Quote(
        "FIXT", "Fixture Company", "USD", "TEST", "UTC", 123.45, 120.0,
        1735686000000, 1735689600000, listOf(120.0, 121.0, 123.45),
        pointTimes = listOf(1735655400000, 1735657200000, 1735678800000),
    )
    private var failRefresh = false
    private var failHistory = false
    private var historyRateLimited = false
    private var historyCalls = 0
    private var historyGate: CompletableDeferred<Unit>? = null
    private var reportedStats = Fundamentals(
            ReportedFigure(3.62e12, "2024-12-30", "USD"), ReportedFigure(25.44, "2024-12-30", null),
            ReportedFigure(0.008, "2024-12-30", null), ReportedFigure(0.97, "2024-09-30", null), System.currentTimeMillis())
    private val provider = object : MarketDataProvider {
        override suspend fun fetchFundamentals(symbol: String) = reportedStats
        override suspend fun fetch(symbol: String): Quote {
            if (failRefresh) throw MarketException("Simulated network outage")
            check(symbol == quote.symbol)
            return quote
        }
        override suspend fun fetchHistory(symbol: String, range: ChartRange): ChartSeries {
            historyCalls++
            check(symbol == quote.symbol)
            historyGate?.await()
            if (historyRateLimited) throw MarketException("History rate limited", true, System.currentTimeMillis() + 60_000, true)
            if (failHistory) throw MarketException("History unavailable")
            return ChartSeries(listOf(110.0, 115.0, 120.0),
                listOf(1735516800000, 1735603200000, 1735689600000), "UTC", 1735693200000)
        }
    }
    private lateinit var store: Store

    @Before fun setUp() {
        context.deleteSharedPreferences(preferenceName)
        store = Store(context, provider, preferenceName)
    }

    @After fun tearDown() {
        context.deleteSharedPreferences(preferenceName)
    }

    private fun showApp(fontScale: Float = 1f) {
        val reviewNoHeader = InstrumentationRegistry.getArguments().getString("reviewNoHeader") == "true"
        if (reviewNoHeader) {
            compose.activityRule.scenario.onActivity { it.enableEdgeToEdge() }
        }
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                if (reviewNoHeader) {
                    FolioApp(providedStore = store)
                } else Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                    Text("TEST DATA · simulated provider")
                    Box(Modifier.weight(1f)) { FolioApp(providedStore = store) }
                }
            }
        }
    }

    private fun screenshot(name: String, viewport: SemanticsNodeInteraction? = null) {
        compose.waitForIdle()
        val bitmap = viewport?.captureToImage()?.asAndroidBitmap() ?: automation.takeScreenshot()
        try {
            File(context.cacheDir, "fixture-$name.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun detailAdaptsToNarrowAndWideWindows() {
        store.putString("appTheme", "Dark")
        val prices = listOf(120.0, 121.5, 120.8, 122.2, 121.7, 124.3, 125.1, 123.7, 124.2, 122.8,
            123.5, 121.4, 122.0, 120.2, 119.5, 121.8, 121.1, 122.7, 122.2, 123.45)
        val times = prices.indices.map { 1735655400000L + it * 300_000L }
        runBlocking {
            store.add(quote.copy(open = 120.25, dayLow = 119.25, dayHigh = 125.50, yearLow = 95.50, yearHigh = 146.75,
                timezone = "America/New_York", points = prices, pointTimes = times, quoteTime = times.last(),
                extended = ExtendedSession(false, listOf(123.10, 123.25), listOf(times.last() + 300_000, times.last() + 600_000))))
        }
        val size = androidx.compose.runtime.mutableStateOf(DpSize(360.dp, 800.dp))
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(size.value)) {
                // These are app viewports; the host phone's cutout isn't part of either simulated display.
                Box(Modifier.fillMaxSize().testTag("detail-viewport").consumeWindowInsets(WindowInsets.safeDrawing)) {
                    FolioApp(requestedSymbol = "FIXT" to 1L, providedStore = store)
                }
            }
        }
        val viewport = compose.onNodeWithTag("detail-viewport")
        val session = compose.onNodeWithText("REGULAR SESSION")
        val fundamentals = compose.onNodeWithText("VALUATION & DIVIDENDS")
        val source = compose.onNodeWithText("Yahoo Finance · May be delayed")
        compose.onNodeWithText("Slide to inspect").assertDoesNotExist()
        check(fundamentals.fetchSemanticsNode().positionInRoot.y > session.fetchSemanticsNode().positionInRoot.y)
        screenshot("detail-narrow", viewport)
        compose.runOnIdle { size.value = DpSize(760.dp, 720.dp) }
        compose.onNodeWithText("Fixture Company").assertExists()
        val left = session.fetchSemanticsNode().positionInRoot
        val right = fundamentals.fetchSemanticsNode().positionInRoot
        check(left.y == right.y && left.x < right.x) { "Expected side by side: $left, $right" }
        screenshot("detail-wide", viewport)
        compose.runOnIdle { size.value = DpSize(760.dp, 960.dp) }
        val chart = compose.onNodeWithContentDescription("Price chart").fetchSemanticsNode()
        val nav = compose.onNode(hasText("Watchlist") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
        val gap = nav.fetchSemanticsNode().boundsInRoot.top - source.fetchSemanticsNode().boundsInRoot.bottom
        with(chart.layoutInfo.density) {
            check(chart.size.height.toDp() > 170.dp) { "Chart did not grow in the taller window" }
            check(gap.toDp() in 0.dp..22.dp) { "Gap above navigation: ${gap.toDp()}" }
        }
        compose.onNodeWithText("95.50 – 146.75").assertIsDisplayed()
        compose.onNodeWithText("As of 2024-09-30").assertIsDisplayed()
        screenshot("detail-tall", viewport)
        compose.runOnIdle { size.value = DpSize(360.dp, 800.dp) }
        source.performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("3.62T USD").assertIsDisplayed()
        screenshot("detail-narrow-statistics", viewport)
    }

    @Test fun populatedScreensPreserveQuoteAndShowFailedRefresh() {
        store.putString("appTheme", "Dark")
        runBlocking { store.add(store.lookup("FIXT")) }
        showApp()
        compose.onNodeWithText("FIXT").assertExists()
        screenshot("watchlist")

        compose.onNodeWithText("FIXT").performClick()
        compose.onNodeWithText("Fixture Company").assertExists()
        screenshot("dark-detail")
        compose.onNodeWithText("Quote: ${exchangeDateTime(quote.quoteTime, quote.timezone)}").assertExists()
        screenshot("detail")

        compose.onNodeWithText("Widgets").performClick()
        compose.onNodeWithText("Fixture Company").assertExists()
        compose.onNodeWithText("123.45").assertExists().assertWidthIsAtLeast(70.dp)
        screenshot("preview")
        compose.onNodeWithText("Wide").performClick()
        screenshot("dark-wide")
        compose.onAllNodesWithText("Watchlist").onFirst().performClick()
        screenshot("dark-tall")
        compose.onNodeWithText("Compact").performClick()
        compose.onNodeWithText("Data").performClick()
        screenshot("dark-data")
        compose.onNode(hasText("Settings") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        screenshot("dark-settings")
        compose.onNodeWithText("Widgets").performClick()

        failRefresh = true
        val result = runBlocking { store.refresh() }
        check(result.attempted == 1 && result.successes == 0)
        check(store.entries.value.single().quote == quote)
        compose.onNodeWithText("Cached · Simulated network outage").assertExists()
        screenshot("preview-error")

        compose.onNodeWithText("Data").performClick()
        compose.onNodeWithText("Last successful refresh: ${dateTime(quote.fetchedAt)}").performScrollTo().assertExists()
        val attemptedAt = store.entries.value.single().attemptedAt
        compose.onNodeWithText("Last refresh attempt: ${dateTime(attemptedAt)}")
            .performScrollTo().assertExists()
        compose.onNodeWithText("Simulated network outage").assertExists()
        screenshot("data-error")
    }

    @Test fun emptyDataOffersFollowAction() {
        store.putString("appTheme", "Dark")
        showApp()
        compose.runOnIdle {
            val window = compose.activity.window
            val bars = WindowCompat.getInsetsController(window, window.decorView)
            check(!bars.isAppearanceLightStatusBars && !bars.isAppearanceLightNavigationBars)
        }
        screenshot("dark-welcome")
        compose.onNodeWithText("Explore the widget preview").performClick()
        compose.onNode(hasText("Watchlist") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        screenshot("empty-watchlist")
        compose.onNodeWithText("Data").performClick()
        screenshot("empty-data")
        compose.onNodeWithText("Follow a stock").performScrollTo().performClick()
        compose.onNodeWithText("Find your next perspective.").assertExists()
        screenshot("dark-add-empty")
    }

    @Test fun lightDesignAndAllPreviewLayouts() {
        store.putString("appTheme", "Light")
        runBlocking {
            store.add(quote)
            store.add(quote.copy(symbol = "DEMO", name = "Example Labs", price = 118.25, points = listOf(120.0, 119.0, 118.25)))
            store.add(quote.copy(symbol = "SAMP", name = "Sample Industries", price = 127.6))
        }
        showApp()
        compose.runOnIdle {
            val window = compose.activity.window
            val bars = WindowCompat.getInsetsController(window, window.decorView)
            check(bars.isAppearanceLightStatusBars && bars.isAppearanceLightNavigationBars)
        }
        screenshot("light-watchlist")
        compose.onNodeWithText("FIXT").performClick()
        screenshot("light-detail")
        compose.onNodeWithText("Data").performClick()
        check(compose.onAllNodesWithText("Stock price time: ${dateTime(quote.quoteTime)}").fetchSemanticsNodes().size == 3)
        screenshot("light-data")
        compose.onNodeWithText("Widgets").performClick()
        screenshot("light-compact")
        compose.onNodeWithText("Wide").performClick()
        screenshot("light-wide")
        compose.onNodeWithText("Wide").assertExists()
        compose.onAllNodesWithText("Watchlist").onFirst().performClick()
        screenshot("light-tall")
        compose.onNodeWithText("Add to home screen ↗").performScrollTo()
        screenshot("light-widget-controls")
        compose.onNode(hasText("Settings") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        screenshot("light-settings")
    }

    @Test fun widgetDesignerSelectsStocksAndAppearance() {
        runBlocking {
            store.add(quote)
            store.add(quote.copy(symbol = "DEMO", name = "Example Labs"))
        }
        showApp()
        compose.onNodeWithText("Widgets").performClick()
        compose.onNodeWithText("FIXT · Change").performScrollTo().performClick()
        compose.onNodeWithText("Choose and order stocks · first is featured").assertExists()
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithContentDescription("Sage widget theme").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Sage widget theme, selected").assertExists()
        compose.onNodeWithText("Quote: ${com.folio.app.widget.widgetDateTime(quote.quoteTime)}").assertExists()
        compose.onNodeWithText("Fetched: ${com.folio.app.widget.widgetDateTime(quote.fetchedAt)}").assertExists()
    }

    @Test fun detailBackAndSettingsPillsKeepSelectionAccessible() {
        store.putString("appTheme", "Dark")
        runBlocking { store.add(quote) }
        showApp()
        compose.onNodeWithText("FIXT").performClick()
        compose.onNodeWithContentDescription("Price chart").assertExists()
        compose.onNodeWithText("14:30").assertExists()
        compose.onNodeWithText("21:00").assertExists()
        compose.onNodeWithText("UTC").assertExists()
        compose.onNode(hasText("Watchlist") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).assertIsSelected()
        compose.onNodeWithContentDescription("Back to watchlist").performClick()
        compose.onNodeWithText("A little clarity.").assertExists()
        compose.onNode(hasText("Settings") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        compose.onNodeWithText("Dark").performScrollTo().assertIsSelected()
        compose.onNodeWithText("Light").assertIsNotSelected().performClick()
        compose.onNodeWithText("Light").assertIsSelected()
        compose.onNodeWithText("Dark").assertIsNotSelected()
        check(store.getString("appTheme", "System") == "Light")
    }

    @Test fun settingsOpensLatestReleaseOnlyOnTapAndRecoversIfNoBrowserIsAvailable() {
        runBlocking { store.add(quote) }
        compose.activityRule.scenario.onActivity { it.enableEdgeToEdge() }
        val opened = mutableListOf<String>()
        var browserAvailable = false
        val handler = object : UriHandler {
            override fun openUri(uri: String) {
                if (!browserAvailable) throw IllegalArgumentException("No browser")
                opened.add(uri)
            }
        }
        compose.setContent {
            CompositionLocalProvider(LocalUriHandler provides handler) { FolioApp(providedStore = store) }
        }
        compose.onNode(hasText("Settings") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        compose.onNodeWithText("Installed version: ${BuildConfig.VERSION_NAME}").performScrollTo().assertExists()
        val link = compose.onNodeWithText("View latest release on GitHub")
        val fallback = compose.onNodeWithText("Copy this link into a browser:", substring = true)
        fallback.assertDoesNotExist()
        link.performScrollTo()
        screenshot("settings-update")
        link.performClick()
        fallback.performScrollTo().assertExists()
        screenshot("settings-update-fallback")
        compose.runOnIdle { check(opened.isEmpty()); browserAvailable = true }
        link.performScrollTo().performClick()
        fallback.assertDoesNotExist()
        compose.runOnIdle { check(opened == listOf("https://github.com/anod/folio/releases/latest")) }
    }

    @Test fun chartRangesKeepTheDailyQuoteAndRecoverFromHistoryFailure() {
        runBlocking { store.add(quote) }
        showApp()
        compose.onNodeWithText("FIXT").performClick()
        compose.onNodeWithText("5D").performClick()
        compose.waitUntil(5_000) { historyCalls == 1 }
        compose.onNodeWithText("5D").assertIsSelected()
        compose.onNodeWithContentDescription("5 trading days").assertExists()
        compose.onNodeWithText("UTC").assertExists()
        compose.onNodeWithText("1M").performClick()
        compose.waitUntil(5_000) { historyCalls == 2 }
        compose.onNodeWithText("5D").performClick()
        compose.onNodeWithText("5D").assertIsSelected()
        check(historyCalls == 2)
        failHistory = true
        compose.onNodeWithText("3M").performScrollTo().performClick()
        compose.waitUntil(5_000) { historyCalls == 3 }
        compose.onNodeWithText("History unavailable").assertExists()
        failHistory = false
        compose.onNodeWithText("Retry chart").performClick()
        compose.waitUntil(5_000) { historyCalls == 4 }
        compose.onNodeWithText("3M").assertIsSelected()
        compose.onNodeWithText("1D").performScrollTo().performClick()
        compose.onNodeWithText("1D").assertIsSelected()
        check(store.entries.value.single().quote == quote)
    }

    @Test fun detailShowsSessionPricesAndDatedStatisticsAcrossChartRanges() {
        store.putString("appTheme", "Dark")
        val q = quote.copy(open = 121.50, dayHigh = 124.00, dayLow = 119.25, yearLow = 95.50, yearHigh = 146.75,
            extended = ExtendedSession(false, listOf(122.45), listOf(quote.quoteTime!! + 300_000)))
        runBlocking { store.add(q) }
        showApp()
        compose.onNodeWithText("FIXT").performClick()
        compose.onNodeWithText("After-hours 122.45  −1.00 (−0.81%)").assertExists()
        screenshot("quote-detail")
        compose.onNodeWithText("6M").performClick()
        compose.onNodeWithText("YTD").performScrollTo().performClick()
        compose.onNodeWithText("YTD").assertIsSelected()
        compose.onNodeWithText("95.50 – 146.75").performScrollTo().assertExists()
        compose.onNodeWithText("3.62T USD").performScrollTo().assertExists()
        compose.onNodeWithText("0.80%").assertExists()
        compose.onNodeWithText("As of 2024-09-30").assertExists()
        compose.onNodeWithText("As of 2024-09-30").performScrollTo()
        screenshot("quote-statistics")
        check(Store(context, provider, preferenceName).entries.value.single().fundamentals != null)
    }

    @Test fun chartHighlightsAndFingerTrackActualIrregularSamples() {
        store.putString("appTheme", "Dark")
        val prices = listOf(120.5, 121.6, 121.3, 122.8, 122.1, 123.6, 123.3, 124.9, 127.28, 124.6,
            125.1, 123.2, 122.9, 124.1, 123.8, 122.2, 123.0, 122.7, 121.3, 122.0, 120.8, 120.4,
            118.23, 120.1, 121.2, 122.5, 122.1, 123.1, 122.9, 123.45)
        val start = java.time.Instant.parse("2026-12-01T14:30:00Z").toEpochMilli()
        val times = ((0..120 step 5) + (160..180 step 5)).map { start + it * 60_000L }
        runBlocking { store.add(quote.copy(points = prices, pointTimes = times, quoteTime = times.last(), timezone = "America/New_York")) }
        showApp()
        compose.onNodeWithText("FIXT").performClick()
        compose.onNodeWithText("High  127.28").assertExists()
        compose.onNodeWithText("Low  118.23").assertExists()
        screenshot("chart-highlights")
        val chart = compose.onNodeWithContentDescription("Price chart")
        chart.performTouchInput { down(Offset(width * .30f, centerY)) }
        compose.onNodeWithText("123.20 USD").assertExists()
        chart.performTouchInput { moveTo(Offset(width * .80f, centerY)) }
        compose.onNodeWithText("122.50 USD").assertExists()
        compose.onNodeWithText("Dec 1, 12:10 EST").assertExists()
        screenshot("chart-inspector")
        chart.performTouchInput { up() }
        compose.onNodeWithText("122.50 USD").assertDoesNotExist()
        compose.onNodeWithText("High  127.28").assertExists()
    }

    @Test fun detailOmitsMissingMetricsAndEntirelyEmptyGroups() {
        store.putString("appTheme", "Dark")
        reportedStats = reportedStats.copy(peRatio = null, quarterlyDividend = null,
            dividendYield = ReportedFigure(0.0, "2024-12-30", null))
        val sparse = quote.copy(previousClose = null, yearLow = 95.50, dayHigh = 124.0)
        runBlocking {
            store.add(sparse)
            store.add(sparse.copy(symbol = "BARE", name = "Price only", yearLow = null, dayHigh = null,
                exchange = null, currency = null, timezone = null, quoteTime = null))
        }
        showApp()
        compose.onNodeWithText("FIXT").performClick()
        compose.onNodeWithText("0.00%").performScrollTo().assertExists()
        listOf("Open", "Previous close", "Day low", "52-week range", "Quarterly dividend / share", "P/E ratio", "—")
            .forEach { compose.onNodeWithText(it).assertDoesNotExist() }
        compose.onNodeWithText("52-week low").assertExists()
        screenshot("detail-available-metrics")
        compose.onNodeWithContentDescription("Back to watchlist").performScrollTo().performClick()
        reportedStats = Fundamentals(null, null, null, null, System.currentTimeMillis())
        compose.onNodeWithText("BARE").performClick()
        compose.waitUntil(5_000) { store.entries.value.single { it.symbol == "BARE" }.fundamentals != null }
        listOf("REGULAR SESSION", "VALUATION & DIVIDENDS", "Stock price time: Unknown").forEach {
            compose.onNodeWithText(it).assertDoesNotExist()
        }
        compose.onNodeWithText("Yahoo Finance · May be delayed").performScrollTo()
        screenshot("detail-price-only")
    }

    @Test fun historyRateLimitAlsoBlocksQuoteRequestsWithoutChangingSavedData() {
        runBlocking {
            store.add(quote)
            historyRateLimited = true
            try {
                store.chartHistory("FIXT", ChartRange.WEEK)
                error("Expected a provider rate limit")
            } catch (e: MarketException) {
                check(e.rateLimited)
            }

            try {
                store.lookup("FIXT")
                error("Expected the shared provider rate limit")
            } catch (e: MarketException) {
                check(e.rateLimited)
            }
            check(store.entries.value.single().quote == quote)
            check(historyCalls == 1)
        }
    }

    @Test fun chartRangeDoesNotMoveDetailsDuringLoading() = checkChartLayoutStability(1f)

    @Test fun chartRangeDoesNotMoveDetailsAtLargeFont() = checkChartLayoutStability(1.5f)

    private fun checkChartLayoutStability(fontScale: Float) {
        runBlocking { store.add(quote) }
        showApp(fontScale)
        compose.onNodeWithText("FIXT").performClick()
        val initial = compose.onNodeWithText("Previous close").fetchSemanticsNode().positionInRoot.y
        val gate = CompletableDeferred<Unit>()
        historyGate = gate
        compose.onNodeWithText("5D").performClick()
        compose.waitUntil(5_000) { historyCalls == 1 }
        compose.onNodeWithText("Loading 5D chart…").assertExists()
        val loading = compose.onNodeWithText("Previous close").fetchSemanticsNode().positionInRoot.y
        gate.complete(Unit)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("UTC").fetchSemanticsNodes().isNotEmpty() }
        val loaded = compose.onNodeWithText("Previous close").fetchSemanticsNode().positionInRoot.y
        check(initial == loading && initial == loaded) { "Detail moved: $initial -> $loading -> $loaded" }
    }

    @Test fun tradingDotsDistinguishActiveFromInactiveEverywhere() {
        val now = System.currentTimeMillis()
        val hour = 3_600_000L
        val live = quote.copy(symbol = "LIVE", name = "Open Session Fixture", quoteTime = now - 60_000, fetchedAt = now - 60_000,
            regularStart = now - hour, regularEnd = now + hour)
        val shut = quote.copy(symbol = "REST", name = "Closed Session Fixture", price = 118.25, points = listOf(120.0, 119.0, 118.25),
            quoteTime = now - 4 * hour, fetchedAt = now - 30 * 60_000, regularStart = now - 10 * hour, regularEnd = now - 3 * hour)
        store.putString("appTheme", InstrumentationRegistry.getArguments().getString("tradingTheme") ?: "Dark")
        runBlocking { store.add(live); store.add(shut) }
        showApp()
        fun count(description: String) =
            compose.onAllNodesWithContentDescription(description, useUnmergedTree = true).fetchSemanticsNodes().size
        compose.waitUntil(5_000) { count("Trading now") >= 1 && count("Not trading now") >= 1 }
        screenshot("trading-watchlist")
        compose.onNodeWithText("LIVE").performClick()
        compose.onNodeWithText("Open Session Fixture").assertExists()
        check(count("Trading now") >= 1)
        screenshot("trading-detail")
        compose.onNodeWithText("Widgets").performClick()
        compose.onAllNodesWithText("Watchlist").onFirst().performClick()
        compose.waitUntil(5_000) { count("Trading now") >= 1 && count("Not trading now") >= 1 }
        screenshot("trading-preview")
        compose.onNodeWithText("Data").performClick()
        compose.waitUntil(5_000) { count("Trading now") >= 1 && count("Not trading now") >= 1 }
        screenshot("trading-data")
    }

    @Test fun largeFontKeepsRefreshTimesAccessible() {
        runBlocking { store.add(quote) }
        showApp(fontScale = 1.5f)
        compose.onNodeWithText("FIXT").performScrollTo().performClick()
        compose.onNodeWithText("Quote: ${exchangeDateTime(quote.quoteTime, quote.timezone)}").assertExists()
        screenshot("large-font-detail")
        compose.onNodeWithText("Data").performClick()
        compose.onNodeWithText("Stock price time: ${dateTime(quote.quoteTime)}").performScrollTo().assertExists()
        compose.onNodeWithText("Last successful refresh: ${dateTime(quote.fetchedAt)}").performScrollTo().assertExists()
    }

    @Test fun exactLookupCanBeSavedAndReopenedWithoutTouchingProductionCache() {
        store.putString("appTheme", "Light")
        showApp()
        compose.onNodeWithText("Illustrative widget preview").assertExists()
        compose.onNodeWithText("Clear prices. Honest timestamps.").assertExists()
        compose.onNodeWithText("Widgets").assertDoesNotExist()
        screenshot("light-welcome")
        compose.onNodeWithText("Choose your first stock").performClick()
        screenshot("light-add-empty")
        compose.onNodeWithText("Symbol").performTextInput("FIXT")
        compose.onNodeWithText("Look up").performClick()
        compose.onNodeWithText("+ Add to watchlist").performScrollTo()
        screenshot("light-add-verified")
        compose.onNodeWithText("+ Add to watchlist").performClick()
        compose.onNodeWithText("FIXT").assertExists()
        check(Store(context, provider, preferenceName).entries.value.single().quote == quote)
    }

    @Test fun stoppingWidgetRefreshAlsoCancelsPendingRetry() {
        val manager = WorkManager.getInstance(context)
        try {
            Refresh.retry(context)
            check(manager.getWorkInfosForUniqueWork("folio-retry").get(5, TimeUnit.SECONDS).any { !it.state.isFinished })
            Refresh.stop(context)
            compose.waitUntil(5_000) {
                manager.getWorkInfosForUniqueWork("folio-retry").get(5, TimeUnit.SECONDS).all { it.state.isFinished }
            }
        } finally {
            Refresh.stop(context)
        }
    }

    @Test fun pinFeedbackDoesNotFollowNavigation() {
        assumeTrue(AppWidgetManager.getInstance(context).isRequestPinAppWidgetSupported)
        showApp()
        compose.onNodeWithText("Explore the widget preview").performClick()
        compose.onNodeWithText("Add to home screen ↗").performScrollTo().performClick()
        compose.waitUntil(5_000) {
            automation.rootInActiveWindow?.packageName?.toString()?.let { it != context.packageName } == true
        }
        check(automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))
        compose.waitUntil(5_000) {
            automation.rootInActiveWindow?.packageName?.toString() == context.packageName
        }
        compose.onNodeWithText("Confirm placement in your launcher.").assertExists()
        compose.onNodeWithText("Data").performClick()
        compose.onNodeWithText("Confirm placement in your launcher.").assertDoesNotExist()
        compose.onNodeWithText("Widgets").performClick()
        compose.onNodeWithText("Confirm placement in your launcher.").assertDoesNotExist()
    }
}
