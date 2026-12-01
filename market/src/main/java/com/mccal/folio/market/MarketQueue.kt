package com.mccal.folio.market

import org.json.JSONArray
import org.json.JSONObject

/**
 * Changes the person has lined up to confirm together, as in Sileo: Get, Update and Remove stack here, a bar says
 * "3 changes · Review", and one Confirm applies them all. Nothing in it has touched the phone.
 *
 * Immutable, so the screen can hold it in state, and small enough to write into saved state as text ([encode]), so it
 * survives a fold, an unfold and Android rebuilding the activity. An app of its own never goes in: Get for one opens
 * its store at once.
 */
data class MarketQueue(val changes: List<QueuedChange> = emptyList()) {
    enum class Op(val id: String) {
        INSTALL("install"), UPDATE("update"), REMOVE("remove");

        companion object {
            fun from(id: String?) = entries.firstOrNull { it.id == id }
        }
    }

    /** One change. [listingKey] is the row it came from (a source and an id); a removal keeps it for the name. */
    data class QueuedChange(val op: Op, val id: String, val name: String, val listingKey: String)

    val size: Int get() = changes.size
    fun isEmpty(): Boolean = changes.isEmpty()

    /** What is queued for package [id], if anything. */
    fun forId(id: String): QueuedChange? = changes.firstOrNull { it.id == id }

    /**
     * Adds [change]. One change per package: queuing it again replaces the earlier one in its place, so "Get" then
     * "Remove" is a removal, never both. Past [MAX] nothing more is taken, and the result says so by being unchanged.
     */
    fun add(change: QueuedChange): MarketQueue {
        val at = changes.indexOfFirst { it.id == change.id }
        if (at >= 0) return copy(changes = changes.toMutableList().also { it[at] = change })
        if (changes.size >= MAX) return this
        return copy(changes = changes + change)
    }

    /** Takes package [id] out of the queue. */
    fun remove(id: String): MarketQueue = copy(changes = changes.filterNot { it.id == id })

    fun clear(): MarketQueue = MarketQueue()

    /** This queue less the changes in [done] that are still here as they were: one changed or added since stays. */
    fun without(done: MarketQueue): MarketQueue = copy(changes = changes.filterNot { it in done.changes })

    val installs: List<QueuedChange> get() = changes.filter { it.op == Op.INSTALL }
    val updates: List<QueuedChange> get() = changes.filter { it.op == Op.UPDATE }
    val removals: List<QueuedChange> get() = changes.filter { it.op == Op.REMOVE }

    /** As text for saved state. [decode] reads it back; anything it can't read is dropped rather than guessed at. */
    fun encode(): String = JSONArray().also { array ->
        changes.forEach { array.put(JSONObject().put("op", it.op.id).put("id", it.id).put("name", it.name).put("key", it.listingKey)) }
    }.toString()

    companion object {
        /** More than this is not a queue anyone reviews line by line. */
        const val MAX = 24

        fun decode(text: String?): MarketQueue {
            val array = text?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return MarketQueue()
            var queue = MarketQueue()
            for (i in 0 until array.length()) {
                val json = array.optJSONObject(i) ?: continue
                val op = Op.from(json.optString("op")) ?: continue
                val id = json.optString("id").takeIf { it.isNotEmpty() } ?: continue
                queue = queue.add(QueuedChange(op, id, json.optString("name", id), json.optString("key")))
            }
            return queue
        }
    }
}
