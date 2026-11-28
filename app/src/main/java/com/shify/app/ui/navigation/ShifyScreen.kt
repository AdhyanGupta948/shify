package com.shify.app.ui.navigation

import java.net.URLEncoder

private fun encodeRouteValue(value: String): String {
    return URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}

sealed class ShifyScreen(val route: String) {
    object Splash : ShifyScreen("splash")
    object Studio : ShifyScreen("studio")
    object Log : ShifyScreen("log")
    object Formats : ShifyScreen("formats")
    object Settings : ShifyScreen("settings")
    object Gallery : ShifyScreen("gallery")

    object Inspector : ShifyScreen("inspector/{fileId}") {
        fun createRoute(fileId: String) = "inspector/${encodeRouteValue(fileId)}"
    }

    object Setup : ShifyScreen("setup/{fileId}") {
        const val BATCH_SENTINEL = "__batch__"
        fun createRoute(fileId: String) = "setup/${encodeRouteValue(fileId)}"
        fun createBatchRoute() = "setup/$BATCH_SENTINEL"
    }

    object Progress : ShifyScreen("progress/{batchId}") {
        fun createRoute(batchId: String) = "progress/${encodeRouteValue(batchId)}"
    }

    object Complete : ShifyScreen("complete/{batchId}?historyId={historyId}") {
        const val HISTORY_SENTINEL = "__history__"
        fun createRoute(batchId: String, historyId: Long? = null): String {
            val hist = historyId ?: -1L
            return "complete/${encodeRouteValue(batchId)}?historyId=$hist"
        }
        fun createHistoryRoute(historyId: Long) = createRoute(HISTORY_SENTINEL, historyId)
    }
}
