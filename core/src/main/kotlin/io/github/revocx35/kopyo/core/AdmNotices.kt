package io.github.revocx35.kopyo.core

/** Rotate active jobs, and show each new outcome for one poll. */
class AdmNotices {
    private var owner: Pair<String, Int>? = null
    private val finished = mutableSetOf<String>()
    private var current: String? = null
    private var activeText: String? = null

    fun active(server: String, user: Int) = activeText.takeIf { owner == (server to user) }

    fun next(server: String, user: Int, updates: List<AdmUpdate>): String? {
        val running = updates.filterNot { it.finished }.sortedBy { it.id }
        val outcomes = updates.filter { it.finished }
        if (owner != (server to user)) {
            owner = server to user
            current = null
            finished.clear()
            finished.addAll(outcomes.map { it.id })
        }
        finished.retainAll(outcomes.map { it.id }.toSet())
        val item = running.firstOrNull { it.id == current } ?: running.firstOrNull()
        activeText = item?.text
        outcomes.firstOrNull { finished.add(it.id) }?.let { return it.text }
        if (running.isEmpty()) return null
        val index = (running.indexOfFirst { it.id == current } + 1) % running.size
        current = running[index].id
        activeText = running[index].text + if (running.size > 1) "  (${index + 1}/${running.size})" else ""
        return activeText
    }
}
