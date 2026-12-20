package com.harsh.pdf.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.harsh.pdf.LibraryVm
import com.harsh.pdf.data.PdfScanner
import com.harsh.pdf.data.SortMode
import com.harsh.pdf.data.ThemeMode
import com.harsh.pdf.data.ViewMode
import com.harsh.pdf.viewer.EditColors
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.scaffold.GlasmioPinnedPage
import io.github.neoruaa.glasmio.scaffold.rememberGlasmioHeaderCollapse
import io.github.neoruaa.glasmio.scaffold.rememberGlasmioHeaderScrollEdge
import io.github.neoruaa.glasmio.ui.GlasmioGroupedList
import io.github.neoruaa.glasmio.ui.GlasmioListRow
import io.github.neoruaa.glasmio.ui.GlasmioSwitch

private class ChoiceRequest(val title: String, val labels: List<String>, val selected: Int, val onPick: (Int) -> Unit)

private val colorNames = listOf("Red", "Orange", "Yellow", "Green", "Blue", "Purple", "Black", "White")

@Composable
fun SettingsScreen(vm: LibraryVm, onGrantAccess: () -> Unit, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val prefs = vm.prefs
    val colors = GlasmioTheme.colors
    val ctx = LocalContext.current
    val glass = remember { runCatching { ctx.assets.open("glasmio_version.txt").bufferedReader().use { it.readText().trim() } }.getOrNull().orEmpty() }
    val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "1.0" }
    val listState = rememberLazyListState()
    val collapse = rememberGlasmioHeaderCollapse(listState)
    val edge = rememberGlasmioHeaderScrollEdge(listState)
    var choice by remember { mutableStateOf<ChoiceRequest?>(null) }
    var confirmReset by remember { mutableStateOf(false) }

    @Composable
    fun Toggle(title: String, symbol: String, checked: Boolean, first: Boolean = false, onChange: (Boolean) -> Unit) {
        GlasmioListRow(
            title = title, systemName = symbol, showTopSeparator = !first, showDisclosure = false,
            onClick = { onChange(!checked) },
            trailing = { GlasmioSwitch(checked, onChange) },
        )
    }

    @Composable
    fun Choice(title: String, symbol: String, labels: List<String>, selected: Int, first: Boolean = false, onPick: (Int) -> Unit) {
        GlasmioListRow(
            title = title, systemName = symbol, showTopSeparator = !first, detail = labels.getOrElse(selected) { "" },
            onClick = { choice = ChoiceRequest(title, labels, selected, onPick) },
        )
    }

    @Composable
    fun Action(title: String, symbol: String, detail: String? = null, first: Boolean = false, destructive: Boolean = false, onClick: () -> Unit) {
        GlasmioListRow(
            title = title, systemName = symbol, showTopSeparator = !first, detail = detail, showDisclosure = false,
            titleColor = if (destructive) colors.destructive else androidx.compose.ui.graphics.Color.Unspecified, onClick = onClick,
        )
    }

    GlasmioPinnedPage(
        title = "Settings", scrollBarState = listState, bottomPadding = 16.dp, onNavigateBack = onClose, actions = {},
        collapseProgress = collapse, topBarBlurProgress = edge,
    ) { padding ->
        LazyColumn(
            state = listState, contentPadding = padding, verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item { LargeTitle("Settings", "Everything you can change in HARSH PDF", false) }

            item { SectionLabel("APPEARANCE") }
            item {
                GlasmioGroupedList {
                    Choice("Theme", "moon", ThemeMode.entries.map { it.label }, vm.themeMode.ordinal, first = true) { vm.setTheme(ThemeMode.entries[it]) }
                    Choice("Library layout", "square.grid.2x2", ViewMode.entries.map { it.label }, vm.viewMode.ordinal) { vm.setView(ViewMode.entries[it]) }
                    Choice("Sort PDFs by", "arrow.up.arrow.down", SortMode.entries.map { it.label }, vm.sortMode.ordinal) { vm.setSort(SortMode.entries[it]) }
                    Toggle("Smooth animations", "sparkles", prefs.smoothMotion) { prefs.smoothMotion = it }
                }
            }
            item { Hint("Turn animations off for the lightest, fastest scrolling on slower phones.") }

            item { SectionLabel("PDF CARDS") }
            item {
                GlasmioGroupedList {
                    Toggle("Show page count", "number", prefs.showPages, first = true) { prefs.showPages = it }
                    Toggle("Show file size", "doc.richtext", prefs.showSize) { prefs.showSize = it }
                    Toggle("Show “Opened …” time", "clock", prefs.showOpened) { prefs.showOpened = it }
                    Choice("Preview quality", "photo", listOf("Light (fastest)", "Normal", "Sharp"), prefs.thumbQuality) { prefs.thumbQuality = it }
                }
            }

            item { SectionLabel("READER") }
            item {
                GlasmioGroupedList {
                    Toggle("Remember last page and zoom", "bookmark", prefs.restorePosition, first = true) { prefs.restorePosition = it }
                    Toggle("Keep screen on while reading", "sun.max", prefs.keepScreenOn) { prefs.keepScreenOn = it }
                    Toggle("Night mode (invert pages)", "moon", prefs.nightMode) { prefs.nightMode = it }
                    Choice("Reader background", "square.on.square", listOf("Automatic", "Light", "Dark", "Black", "Sepia"), prefs.viewerBg) { prefs.viewerBg = it }
                    Choice("Space between pages", "rectangle.stack", listOf("Small", "Medium", "Large"), prefs.pageGap) { prefs.pageGap = it }
                    Choice("Double-tap zoom", "plus.magnifyingglass", listOf("2×", "2.5×", "3×"), prefs.doubleTapZoom) { prefs.doubleTapZoom = it }
                }
            }

            item { SectionLabel("EDITING & EXPORT") }
            item {
                GlasmioGroupedList {
                    Choice(
                        "Save edited PDFs", "square.and.arrow.down", listOf("Next to the original", "In Documents/HARSH PDF"),
                        if (prefs.saveNextToOriginal) 0 else 1, first = true,
                    ) { prefs.saveNextToOriginal = it == 0 }
                    Choice("JPG export size", "photo.on.rectangle", listOf("Standard (1600 px)", "High (2400 px)", "Maximum (3000 px)"), prefs.jpgQuality) { prefs.jpgQuality = it }
                    Choice(
                        "Default pen colour", "pencil.tip", colorNames,
                        EditColors.indexOf(prefs.penColor).coerceAtLeast(0),
                    ) { prefs.penColor = EditColors[it] }
                    Choice(
                        "Default pen thickness", "pencil.line", listOf("Thin", "Medium", "Thick"),
                        when { prefs.penWidthPct <= 3 -> 0; prefs.penWidthPct >= 6 -> 2; else -> 1 },
                    ) { prefs.penWidthPct = intArrayOf(2, 4, 7)[it] }
                }
            }

            item { SectionLabel("STORAGE & ACCESS") }
            item {
                GlasmioGroupedList {
                    val granted = PdfScanner.hasAllFilesAccess()
                    Action("All files access", "lock.open", if (granted) "Allowed" else "Not allowed", first = true) { if (!granted) onGrantAccess() }
                    Action("Scan library again", "arrow.clockwise", "${vm.docs.size} PDFs") { vm.refresh(); vm.toast("Scanning…") }
                    Action("Clear preview cache", "trash") { vm.clearThumbnailCache() }
                    Action("Clear recent history", "clock") { vm.clearRecents(); vm.toast("Recent history cleared") }
                }
            }

            item { SectionLabel("UPDATES") }
            item {
                GlasmioGroupedList {
                    Toggle("Check for updates on start", "arrow.clockwise", prefs.autoUpdateCheck, first = true) { prefs.autoUpdateCheck = it }
                    Action("Check for updates now", "arrow.down.doc", "Version $version") { vm.checkForUpdates(manual = true) }
                    Action("Releases on GitHub", "info.circle", com.harsh.pdf.data.Updater.REPO) {
                        vm.openUrl("https://github.com/${com.harsh.pdf.data.Updater.REPO}/releases")
                    }
                }
            }
            item { Hint("Updates are downloaded from the GitHub Releases of this project and installed with the normal Android installer.") }

            item { SectionLabel("ABOUT") }
            item {
                GlasmioGroupedList {
                    Action("HARSH PDF", "info.circle", "Version $version", first = true) { }
                    Action("Liquid Glass engine", "sparkles", "Glasmio ${glass.removePrefix("v").ifBlank { "?" }}") { }
                    Action("Reset all settings", "arrow.counterclockwise", destructive = true) { confirmReset = true }
                }
            }
            item { Hint("Built with the Glasmio Liquid Glass library for Jetpack Compose.") }
        }
    }

    choice?.let { c ->
        ActionSheet(
            c.title, null,
            c.labels.mapIndexed { i, label ->
                SheetAction(label, if (i == c.selected) "checkmark.circle.fill" else "circle") { c.onPick(i) }
            },
            onDismiss = { choice = null },
        )
    }
    if (confirmReset) io.github.neoruaa.glasmio.ui.GlasmioAlertDialog(
        onDismissRequest = { confirmReset = false },
        title = "Reset all settings?", message = "Your PDFs, folders and bookmarks are not touched.",
        buttons = listOf(
            io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec("Cancel", { confirmReset = false }, io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole.Cancel),
            io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec("Reset", { confirmReset = false; vm.resetSettings() }, io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole.Destructive),
        ),
    )
}

@Composable
private fun Hint(text: String) {
    Text(text, style = IosTypography.footnote, color = GlasmioTheme.colors.secondaryContent, modifier = Modifier.padding(horizontal = 8.dp))
}
