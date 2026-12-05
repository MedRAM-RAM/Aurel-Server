package com.jellyarr.app.acquire

/** Small text rules the screens share. Pure, so they can be tested. */
object RequestText {
    /** "S01E01–E03, S01E05, S02E01" for a list of episodes. */
    @JvmStatic
    fun summarize(wanted: List<EpisodeKey>): String {
        if (wanted.isEmpty()) return ""
        val out = ArrayList<String>()
        for ((season, eps) in wanted.groupBy { it.season }.toSortedMap()) {
            val sorted = eps.map { it.episode }.distinct().sorted()
            var i = 0
            while (i < sorted.size) {
                var j = i
                while (j + 1 < sorted.size && sorted[j + 1] == sorted[j] + 1) j++
                out.add(
                    if (j == i) "S%02dE%02d".format(season, sorted[i])
                    else "S%02dE%02d–E%02d".format(season, sorted[i], sorted[j]),
                )
                i = j + 1
            }
        }
        return out.joinToString(", ")
    }

    /** True when an ISO date ("2024-03-01T00:00:00Z") is after [today] ("2024-02-28"). Unknown dates are not future. */
    @JvmStatic
    fun isFuture(released: String?, today: String): Boolean {
        if (released == null || released.length < 10) return false
        return released.substring(0, 10) > today
    }
}
