package com.harsh.pdf.data

import android.content.Context

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("harsh_prefs", Context.MODE_PRIVATE)

    var sortMode: SortMode
        get() = enumOf(sp.getString("sort", null), SortMode.DateNew)
        set(v) { sp.edit().putString("sort", v.name).apply() }

    var viewMode: ViewMode
        get() = enumOf(sp.getString("view", null), ViewMode.Auto)
        set(v) { sp.edit().putString("view", v.name).apply() }

    var themeMode: ThemeMode
        get() = enumOf(sp.getString("theme", null), ThemeMode.System)
        set(v) { sp.edit().putString("theme", v.name).apply() }

    private inline fun <reified E : Enum<E>> enumOf(name: String?, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default
}
