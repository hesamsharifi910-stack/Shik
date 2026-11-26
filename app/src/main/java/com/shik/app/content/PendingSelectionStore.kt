package com.shik.app.content

/** In-memory hand-off point for the connection and transfer phases. */
object PendingSelectionStore {
    @Volatile
    private var currentItems: List<ShikContentItem> = emptyList()

    fun replace(items: List<ShikContentItem>) {
        currentItems = items.toList()
    }

    fun peek(): List<ShikContentItem> = currentItems

    fun clear() {
        currentItems = emptyList()
    }
}
