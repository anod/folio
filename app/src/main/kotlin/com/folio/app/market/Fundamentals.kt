package com.folio.app.market

import org.json.JSONException
import org.json.JSONObject

data class ReportedFigure(val value: Double, val asOf: String, val currency: String?)

data class Fundamentals(
    val marketCap: ReportedFigure?,
    val peRatio: ReportedFigure?,
    val dividendYield: ReportedFigure?,
    val quarterlyDividend: ReportedFigure?,
    val fetchedAt: Long,
)

internal const val FIGURE_TYPES = "trailingMarketCap,trailingPeRatio,trailingDividendYield,quarterlyDPS"

fun parseFundamentals(body: String, symbol: String, fetchedAt: Long): Fundamentals {
    try {
        val series = JSONObject(body).getJSONObject("timeseries")
        series.optJSONObject("error")?.let { throw MarketException(it.optString("description", "Statistics unavailable")) }
        val rows = series.getJSONArray("result")
        val figures = mutableMapOf<String, ReportedFigure>()
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            val meta = row.getJSONObject("meta")
            if (!symbol.equals(meta.getJSONArray("symbol").optString(0), ignoreCase = true)) continue
            val type = meta.getJSONArray("type").getString(0)
            val observations = row.optJSONArray(type) ?: continue
            for (j in 0 until observations.length()) {
                val observation = observations.optJSONObject(j) ?: continue
                val date = observation.optString("asOfDate")
                if (date.isBlank() || date <= (figures[type]?.asOf ?: "")) continue
                val value = observation.optJSONObject("reportedValue")?.optDouble("raw", Double.NaN)
                    ?: observation.optDouble("dataValue", Double.NaN)
                if (!value.isFinite() || (type != "trailingPeRatio" && value < 0)) continue
                val currency = observation.optString("currencyCode").takeUnless { it.isBlank() || it == "null" }
                figures[type] = ReportedFigure(value, date, currency)
            }
        }
        return Fundamentals(figures["trailingMarketCap"], figures["trailingPeRatio"], figures["trailingDividendYield"],
            figures["quarterlyDPS"], fetchedAt)
    } catch (e: JSONException) {
        throw MarketException("Provider statistics could not be read")
    }
}
