package com.folio.app.market

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class Quote(
    val symbol: String,
    val name: String,
    val currency: String?,
    val exchange: String?,
    val timezone: String?,
    val price: Double,
    val previousClose: Double?,
    val quoteTime: Long?,
    val fetchedAt: Long,
    val points: List<Double>,
    val previousCloseFallback: Boolean = false,
    val regularStart: Long? = null,
    val regularEnd: Long? = null,
    val pointTimes: List<Long> = emptyList(),
    val open: Double? = null,
    val dayHigh: Double? = null,
    val dayLow: Double? = null,
    val yearHigh: Double? = null,
    val yearLow: Double? = null,
    val extended: ExtendedSession? = null,
) {
    val change: Double? get() = previousClose?.takeUnless { previousCloseFallback }?.let { price - it }
    val percent: Double? get() = previousClose?.takeUnless { previousCloseFallback }?.takeIf { it != 0.0 }?.let { (price - it) / it * 100 }
}

data class ExtendedSession(val preMarket: Boolean, val points: List<Double>, val times: List<Long>) {
    val label: String get() = if (preMarket) "Pre-market" else "After-hours"
}

data class Entry(
    val symbol: String,
    val quote: Quote? = null,
    val attemptedAt: Long? = null,
    val outcome: String? = null,
    val retryAfter: Long? = null,
    val failures: Int = 0,
    val fundamentals: Fundamentals? = null,
)

enum class ChartRange(val label: String, val description: String, val providerRange: String, val interval: String) {
    DAY("1D", "Intraday", "1d", "5m"),
    WEEK("5D", "5 trading days", "5d", "1h"),
    MONTH("1M", "1 month", "1mo", "1d"),
    SIX_MONTHS("6M", "6 months", "6mo", "1d"),
    YEAR_TO_DATE("YTD", "Year to date", "ytd", "1wk"),
    THREE_MONTHS("3M", "3 months", "3mo", "1d"),
    YEAR("1Y", "1 year", "1y", "1wk"),
}

data class ChartSeries(
    val points: List<Double>,
    val pointTimes: List<Long>,
    val timezone: String?,
    val fetchedAt: Long,
)

interface MarketDataProvider {
    suspend fun fetch(symbol: String): Quote
    suspend fun fetchHistory(symbol: String, range: ChartRange): ChartSeries =
        throw MarketException("Historical charts are not available from this provider.")
    suspend fun fetchFundamentals(symbol: String): Fundamentals =
        throw MarketException("Statistics are not available from this provider.")
}

class MarketException(message: String, val retryable: Boolean = false, val retryAfter: Long? = null, val rateLimited: Boolean = false) : Exception(message)

fun normalizeSymbol(input: String): String {
    val symbol = input.trim().uppercase(java.util.Locale.ROOT)
    if (!symbol.matches(Regex("[A-Z0-9][A-Z0-9.\\-^=]{0,24}"))) {
        throw MarketException("Enter a valid exact symbol.")
    }
    return symbol
}

private fun JSONObject.finiteNumber(key: String): Double? {
    if (isNull(key)) return null
    return optDouble(key, Double.NaN).takeIf { it.isFinite() && it > 0 }
}

fun retryAfterDeadline(value: String?, now: Long): Long? {
    if (value.isNullOrBlank()) return null
    val seconds = value.trim().toLongOrNull()
    if (seconds != null) {
        if (seconds < 0) return null
        return if (seconds > (Long.MAX_VALUE - now) / 1000) Long.MAX_VALUE else now + seconds * 1000
    }
    return try {
        java.time.ZonedDateTime.parse(value, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
    } catch (_: java.time.format.DateTimeParseException) { null }
}

private fun JSONObject.millis(key: String) = optLong(key, 0).takeIf { it in 1..Long.MAX_VALUE / 1000 }?.times(1000)

private fun JSONObject.period(): LongRange? {
    val start = millis("start") ?: return null
    val end = millis("end")?.takeIf { it > start } ?: return null
    return start until end
}

fun parseQuote(body: String, requested: String, fetchedAt: Long, range: ChartRange = ChartRange.DAY): Quote {
    try {
        val chart = JSONObject(body).getJSONObject("chart")
        val error = chart.optJSONObject("error")
        if (error != null) throw MarketException(error.optString("description", "Symbol unavailable"))
        val results = chart.optJSONArray("result") ?: throw MarketException("Symbol unavailable")
        val result = results.optJSONObject(0) ?: throw MarketException("Symbol unavailable")
        val meta = result.getJSONObject("meta")
        val previous = meta.finiteNumber("chartPreviousClose") ?: meta.finiteNumber("previousClose")
        val live = meta.finiteNumber("regularMarketPrice")
        val price = live ?: previous ?: throw MarketException("Provider returned no usable price")
        val quotes = result.optJSONObject("indicators")?.optJSONArray("quote")?.optJSONObject(0)
        val closes = quotes?.optJSONArray("close")
        val times = result.optJSONArray("timestamp")
        val periods = meta.optJSONObject("currentTradingPeriod")
        val chartPeriods = meta.optJSONObject("tradingPeriods")
        fun window(name: String): LongRange? = chartPeriods?.optJSONArray(name)?.optJSONArray(0)?.optJSONObject(0)?.period()
            ?: periods?.optJSONObject(name)?.period()
        val regular = window("regular")
        val pre = window("pre")
        val post = window("post")
        val quoteTime = if (live != null) meta.millis("regularMarketTime") else null
        val points = mutableListOf<Double>()
        val pointTimes = mutableListOf<Long>()
        val extendedPoints = mutableListOf<Double>()
        val extendedTimes = mutableListOf<Long>()
        var preMarket = false
        var open = meta.finiteNumber("regularMarketOpen")
        var lastTime = 0L
        if (closes != null && times != null) {
            for (i in 0 until minOf(closes.length(), times.length())) {
                val time = times.optLong(i, 0).takeIf { it in 1..Long.MAX_VALUE / 1000 }?.times(1000) ?: continue
                if (range == ChartRange.DAY && open == null && time == regular?.first) {
                    open = quotes.optJSONArray("open")?.optDouble(i, Double.NaN)?.takeIf { it.isFinite() && it > 0 }
                }
                val value = closes.optDouble(i, Double.NaN)
                if (!value.isFinite() || value <= 0 || time <= lastTime) continue
                lastTime = time
                val inPre = pre?.contains(time) == true
                if (range == ChartRange.DAY && (inPre || post?.contains(time) == true)) {
                    // Extended prices compare with the last regular trade, never with yesterday's daily baseline.
                    if (quoteTime == null || time <= quoteTime) continue
                    if (preMarket != inPre) { extendedPoints.clear(); extendedTimes.clear() }
                    preMarket = inPre
                    extendedPoints.add(value)
                    extendedTimes.add(time)
                } else {
                    if (range == ChartRange.DAY && regular != null && (pre != null || post != null) && time !in regular &&
                        time != quoteTime) continue
                    points.add(value)
                    pointTimes.add(time)
                }
            }
        }
        fun text(key: String): String? = meta.optString(key).takeIf { it.isNotBlank() && it != "null" }
        return Quote(
            symbol = text("symbol") ?: requested,
            name = text("shortName") ?: text("longName") ?: requested,
            currency = text("currency"),
            exchange = text("fullExchangeName") ?: text("exchangeName"),
            timezone = text("exchangeTimezoneName"),
            price = price,
            previousClose = previous,
            quoteTime = quoteTime,
            fetchedAt = fetchedAt,
            points = points.takeLast(200),
            previousCloseFallback = live == null,
            regularStart = periods?.optJSONObject("regular")?.millis("start"),
            regularEnd = periods?.optJSONObject("regular")?.millis("end"),
            pointTimes = pointTimes.takeLast(200),
            open = open,
            dayHigh = meta.finiteNumber("regularMarketDayHigh"),
            dayLow = meta.finiteNumber("regularMarketDayLow"),
            yearHigh = meta.finiteNumber("fiftyTwoWeekHigh"),
            yearLow = meta.finiteNumber("fiftyTwoWeekLow"),
            extended = if (extendedTimes.isEmpty()) null else ExtendedSession(preMarket, extendedPoints.takeLast(200), extendedTimes.takeLast(200)),
        )
    } catch (e: MarketException) {
        throw e
    } catch (e: org.json.JSONException) {
        throw MarketException("Provider response could not be read")
    }
}

class YahooProvider : MarketDataProvider {
    override suspend fun fetch(symbol: String): Quote = chart(symbol, ChartRange.DAY)

    override suspend fun fetchHistory(symbol: String, range: ChartRange): ChartSeries {
        val quote = chart(symbol, range)
        if (quote.points.size < 2 || quote.pointTimes.size != quote.points.size) {
            throw MarketException("No chart data is available for ${range.label}.")
        }
        return ChartSeries(quote.points, quote.pointTimes, quote.timezone, quote.fetchedAt)
    }

    private fun encodedSymbol(symbol: String) = URLEncoder.encode(normalizeSymbol(symbol), StandardCharsets.UTF_8.name())

    private suspend fun chart(symbol: String, range: ChartRange): Quote {
        val path = "v8/finance/chart/${encodedSymbol(symbol)}?range=${range.providerRange}&interval=${range.interval}"
        return request(path + if (range == ChartRange.DAY) "&includePrePost=true" else "") { body, now ->
            parseQuote(body, symbol, now, range)
        }
    }

    override suspend fun fetchFundamentals(symbol: String): Fundamentals {
        val end = System.currentTimeMillis() / 1000
        val path = "ws/fundamentals-timeseries/v1/finance/timeseries/${encodedSymbol(symbol)}" +
            "?type=$FIGURE_TYPES&period1=${end - 365 * 86_400}&period2=$end"
        return request(path) { body, now -> parseFundamentals(body, symbol, now) }
    }

    private suspend fun <T> request(path: String, parse: (String, Long) -> T): T = withContext(Dispatchers.IO) {
        val connection = URL("https://query1.finance.yahoo.com/$path").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("User-Agent", "Folio Android")
            when (val status = connection.responseCode) {
                200 -> parse(connection.inputStream.bufferedReader().use { it.readText() }, System.currentTimeMillis())
                404 -> throw MarketException("Symbol unavailable")
                429 -> {
                    val retry = retryAfterDeadline(connection.getHeaderField("Retry-After"), System.currentTimeMillis())
                        ?: System.currentTimeMillis() + 15 * 60_000
                    throw MarketException("Rate limited by provider; retry after ${dateTime(retry)}", true, retry, true)
                }
                in 500..599 -> throw MarketException("Provider unavailable (HTTP $status)", true,
                    retryAfterDeadline(connection.getHeaderField("Retry-After"), System.currentTimeMillis()))
                else -> throw MarketException("Provider request failed (HTTP $status)")
            }
        } catch (e: java.io.IOException) {
            throw MarketException("Network unavailable: ${e.localizedMessage ?: "connection failed"}", true)
        } finally {
            connection.disconnect()
        }
    }
}
