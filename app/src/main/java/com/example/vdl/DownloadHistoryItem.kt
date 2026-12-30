package com.example.vdl

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class DownloadHistoryItem(
    val id: String,
    val title: String,
    val formatLabel: String,
    val uriString: String,
    val mimeType: String,
    val sizeBytes: Long,
    val timestamp: Long,
    val isAudio: Boolean
)

class HistoryStore(context: Context) {
    private val prefs = context.getSharedPreferences("vdl_history", Context.MODE_PRIVATE)

    fun loadAll(): MutableList<DownloadHistoryItem> {
        val raw = prefs.getString(KEY_ITEMS, null) ?: return mutableListOf()
        val list = mutableListOf<DownloadHistoryItem>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    DownloadHistoryItem(
                        id = obj.optString("id"),
                        title = obj.optString("title"),
                        formatLabel = obj.optString("formatLabel"),
                        uriString = obj.optString("uriString"),
                        mimeType = obj.optString("mimeType"),
                        sizeBytes = obj.optLong("sizeBytes", 0L),
                        timestamp = obj.optLong("timestamp", 0L),
                        isAudio = obj.optBoolean("isAudio", false)
                    )
                )
            }
        } catch (_: Exception) {
        }
        return list
    }

    fun saveAll(items: List<DownloadHistoryItem>) {
        val arr = JSONArray()
        items.take(100).forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("formatLabel", item.formatLabel)
                    put("uriString", item.uriString)
                    put("mimeType", item.mimeType)
                    put("sizeBytes", item.sizeBytes)
                    put("timestamp", item.timestamp)
                    put("isAudio", item.isAudio)
                }
            )
        }
        prefs.edit().putString(KEY_ITEMS, arr.toString()).apply()
    }

    companion object {
        private const val KEY_ITEMS = "items_json"
    }
}
