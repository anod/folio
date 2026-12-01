package com.folio.app.market

import org.json.JSONArray
import org.json.JSONObject

private fun JSONObject.optionalDouble(key: String) = if (isNull(key)) null else getDouble(key)
private fun JSONObject.doubles(key: String) = optJSONArray(key)?.let { a -> List(a.length()) { a.getDouble(it) } }.orEmpty()
private fun JSONObject.longs(key: String) = optJSONArray(key)?.let { a -> List(a.length()) { a.getLong(it) } }.orEmpty()

private fun JSONObject.figure(key: String) = optJSONObject(key)?.let {
    ReportedFigure(it.getDouble("value"), it.getString("asOf"), it.optString("currency").ifEmpty { null })
}

private fun ReportedFigure.json() = JSONObject().put("value", value).put("asOf", asOf).put("currency", currency)

fun decodeEntries(json: String): List<Entry> {
    val array = JSONArray(json)
    return (0 until array.length()).map { i ->
        val obj = array.getJSONObject(i)
        val quote = obj.optJSONObject("quote")?.let { q ->
            Quote(q.getString("symbol"), q.getString("name"), q.optString("currency").ifEmpty { null },
                q.optString("exchange").ifEmpty { null }, q.optString("timezone").ifEmpty { null },
                q.getDouble("price"), if (q.isNull("previous")) null else q.getDouble("previous"),
                if (q.isNull("quoteTime")) null else q.getLong("quoteTime"), q.getLong("fetchedAt"),
                q.doubles("points"), q.optBoolean("fallback"),
                if (q.isNull("regularStart")) null else q.getLong("regularStart"),
                if (q.isNull("regularEnd")) null else q.getLong("regularEnd"),
                q.longs("pointTimes"), open = q.optionalDouble("open"), dayHigh = q.optionalDouble("dayHigh"),
                dayLow = q.optionalDouble("dayLow"), yearHigh = q.optionalDouble("yearHigh"), yearLow = q.optionalDouble("yearLow"),
                extended = q.optJSONObject("extended")?.let {
                    ExtendedSession(it.getBoolean("preMarket"), it.doubles("points"), it.longs("times"))
                })
        }
        Entry(obj.getString("symbol"), quote,
            if (obj.isNull("attemptedAt")) null else obj.getLong("attemptedAt"),
            obj.optString("outcome").ifEmpty { null },
            if (obj.isNull("retryAfter")) null else obj.getLong("retryAfter"),
            obj.optInt("failures", 0), obj.optJSONObject("fundamentals")?.let {
                Fundamentals(it.figure("cap"), it.figure("pe"), it.figure("yield"), it.figure("dividend"), it.getLong("fetchedAt"))
            })
    }
}

fun encodeEntries(entries: List<Entry>): String {
    val array = JSONArray()
    entries.forEach { entry ->
        val o = JSONObject().put("symbol", entry.symbol)
            .put("attemptedAt", entry.attemptedAt ?: JSONObject.NULL)
            .put("outcome", entry.outcome ?: "")
            .put("retryAfter", entry.retryAfter ?: JSONObject.NULL)
            .put("failures", entry.failures)
        entry.fundamentals?.let { f ->
            o.put("fundamentals", JSONObject().put("fetchedAt", f.fetchedAt)
                .put("cap", f.marketCap?.json()).put("pe", f.peRatio?.json())
                .put("yield", f.dividendYield?.json()).put("dividend", f.quarterlyDividend?.json()))
        }
        entry.quote?.let { q ->
            o.put("quote", JSONObject().put("symbol", q.symbol).put("name", q.name)
                .put("currency", q.currency ?: "").put("exchange", q.exchange ?: "")
                .put("timezone", q.timezone ?: "").put("price", q.price)
                .put("previous", q.previousClose ?: JSONObject.NULL)
                .put("quoteTime", q.quoteTime ?: JSONObject.NULL).put("fetchedAt", q.fetchedAt)
                .put("points", JSONArray(q.points)).put("fallback", q.previousCloseFallback)
                .put("pointTimes", JSONArray(q.pointTimes))
                .put("open", q.open).put("dayHigh", q.dayHigh).put("dayLow", q.dayLow)
                .put("yearHigh", q.yearHigh).put("yearLow", q.yearLow)
                .put("extended", q.extended?.let { JSONObject().put("preMarket", it.preMarket)
                    .put("points", JSONArray(it.points)).put("times", JSONArray(it.times)) })
                .put("regularStart", q.regularStart ?: JSONObject.NULL).put("regularEnd", q.regularEnd ?: JSONObject.NULL))
        }
        array.put(o)
    }
    return array.toString()
}
