package com.harsh.pdf.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Tiny JSON persistence for recents, reading positions, bookmarks and folders (no database needed). */
class LocalStore(context: Context) {
    private val file = File(context.filesDir, "harsh_state.json")

    @Synchronized
    fun load(): StoreData {
        if (!file.exists()) return StoreData()
        return try {
            val root = JSONObject(file.readText())
            val recents = root.optJSONArray("recents").toList { o ->
                RecentEntry(
                    path = o.getString("path"),
                    lastOpenedMs = o.optLong("t"),
                    page = o.optInt("page", 0),
                    scale = o.optDouble("scale", 1.0).toFloat(),
                )
            }
            val bookmarks = HashMap<String, List<Int>>()
            root.optJSONObject("bookmarks")?.let { b ->
                b.keys().forEach { key ->
                    val arr = b.optJSONArray(key) ?: return@forEach
                    bookmarks[key] = List(arr.length()) { arr.getInt(it) }
                }
            }
            val collections = root.optJSONArray("collections").toList { o ->
                val paths = o.optJSONArray("paths")
                PdfCollection(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    paths = if (paths == null) emptyList() else List(paths.length()) { paths.getString(it) },
                    createdMs = o.optLong("created"),
                )
            }
            StoreData(recents, bookmarks, collections)
        } catch (_: Exception) {
            StoreData()
        }
    }

    @Synchronized
    fun save(data: StoreData) {
        val root = JSONObject()
        root.put("recents", JSONArray().also { arr ->
            data.recents.forEach {
                arr.put(JSONObject().put("path", it.path).put("t", it.lastOpenedMs).put("page", it.page).put("scale", it.scale.toDouble()))
            }
        })
        root.put("bookmarks", JSONObject().also { b ->
            data.bookmarks.forEach { (k, v) -> b.put(k, JSONArray(v)) }
        })
        root.put("collections", JSONArray().also { arr ->
            data.collections.forEach { c ->
                arr.put(JSONObject().put("id", c.id).put("name", c.name).put("created", c.createdMs).put("paths", JSONArray(c.paths)))
            }
        })
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(root.toString())
        if (!tmp.renameTo(file)) {
            file.writeText(root.toString())
            tmp.delete()
        }
    }

    private inline fun <T> JSONArray?.toList(map: (JSONObject) -> T): List<T> {
        if (this == null) return emptyList()
        val out = ArrayList<T>(length())
        for (i in 0 until length()) {
            val o = optJSONObject(i) ?: continue
            try { out.add(map(o)) } catch (_: Exception) { /* skip corrupt entry */ }
        }
        return out
    }
}
