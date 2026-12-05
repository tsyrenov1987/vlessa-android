package app.vlessa

import java.util.TreeMap
import org.json.JSONArray
import org.json.JSONObject

/** Bytes the tunnel carried, by day (days since 1970, the phone's zone), the last [KEEP] days. Kept on the phone only. */
class TrafficLog private constructor(private val days: TreeMap<Long, LongArray>) {
    data class Day(val day: Long, val up: Long, val down: Long)

    fun add(day: Long, up: Long, down: Long) {
        val d = days.getOrPut(day) { LongArray(2) }
        d[0] += up
        d[1] += down
        while (days.isNotEmpty() && days.firstKey() <= day - KEEP) days.pollFirstEntry()
    }

    /** The [n] days ending with [today], oldest first; a day with no record is a day of zeros. */
    fun last(n: Int, today: Long): List<Day> = (today - n + 1..today).map { Day(it, days[it]?.get(0) ?: 0, days[it]?.get(1) ?: 0) }

    fun json(): String = JSONObject().apply { days.forEach { (k, v) -> put(k.toString(), JSONArray().put(v[0]).put(v[1])) } }.toString()

    companion object {
        const val KEEP = 30

        /** A missing or broken record is an empty one: the count starts again rather than fail. */
        fun parse(json: String?): TrafficLog {
            val days = TreeMap<Long, LongArray>()
            runCatching {
                val o = JSONObject(json.orEmpty())
                o.keys().forEach { k -> o.getJSONArray(k).let { days[k.toLong()] = longArrayOf(it.getLong(0), it.getLong(1)) } }
            }.onFailure { days.clear() }
            return TrafficLog(days)
        }
    }
}

/** Turns the core's running totals for a session into what was carried since the last look. */
class TrafficMeter {
    private var up = 0L
    private var down = 0L

    /** Totals below the last ones are a core that started over: all of them are new. */
    fun since(upTotal: Long, downTotal: Long): Pair<Long, Long> {
        val fresh = upTotal < up || downTotal < down
        val d = if (fresh) upTotal to downTotal else upTotal - up to downTotal - down
        up = upTotal
        down = downTotal
        return d
    }
}
