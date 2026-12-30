package io.github.revocx35.kopyo.core

class AdmNotices {
    private var owner: Pair<String, Int>? = null
    private val shown = mutableMapOf<String, String>()

    fun next(server: String, user: Int, updates: List<AdmUpdate>): String? {
        if (owner != (server to user)) {
            owner = server to user
            shown.clear()
            for (item in updates) if (item.finished) shown[item.id] = item.text
        }
        shown.keys.retainAll(updates.map { it.id }.toSet())
        val item = updates.firstOrNull { shown[it.id] != it.text } ?: return null
        shown[item.id] = item.text
        return item.text
    }
}
