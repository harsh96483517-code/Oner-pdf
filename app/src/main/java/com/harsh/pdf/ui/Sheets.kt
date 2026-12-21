package com.harsh.pdf.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.harsh.pdf.LibraryVm
import com.harsh.pdf.data.PdfDoc
import com.harsh.pdf.data.PdfOps
import com.harsh.pdf.data.formatSize
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import io.github.neoruaa.glasmio.ui.GlasmioAlertFieldGroup
import io.github.neoruaa.glasmio.ui.GlasmioAlertTextField
import io.github.neoruaa.glasmio.ui.GlasmioBottomSheet
import io.github.neoruaa.glasmio.ui.GlasmioButton
import io.github.neoruaa.glasmio.ui.GlasmioButtonSize
import io.github.neoruaa.glasmio.ui.GlasmioGroupedList
import io.github.neoruaa.glasmio.ui.GlasmioListRow
import io.github.neoruaa.glasmio.ui.GlasmioTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.text.DateFormat
import java.util.Date

@Composable
private fun SheetTitle(text: String, sub: String? = null) {
    val colors = GlasmioTheme.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp)) {
        Text(text, style = IosTypography.title2, fontWeight = FontWeight.Bold, color = colors.content, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (sub != null) Text(sub, style = IosTypography.footnote, color = colors.secondaryContent)
    }
}

data class SheetAction(val title: String, val symbol: String, val destructive: Boolean = false, val onClick: () -> Unit)

/** Liquid action sheet: a titled group of tappable rows. */
@Composable
fun ActionSheet(title: String, subtitle: String?, actions: List<SheetAction>, onDismiss: () -> Unit) {
    val colors = GlasmioTheme.colors
    GlasmioBottomSheet(onDismissRequest = onDismiss, fitContent = true, title = title) {
        SheetTitle(title, subtitle)
        Spacer(Modifier.height(8.dp))
        GlasmioGroupedList(Modifier.padding(horizontal = 16.dp)) {
            actions.forEachIndexed { i, a ->
                GlasmioListRow(
                    title = a.title, systemName = a.symbol, showTopSeparator = i > 0, showDisclosure = false,
                    titleColor = if (a.destructive) colors.destructive else Color.Unspecified,
                    onClick = { onDismiss(); a.onClick() },
                )
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
fun DocActionSheet(
    doc: PdfDoc, onDismiss: () -> Unit,
    onOpen: () -> Unit, onEdit: () -> Unit, onRename: () -> Unit, onShare: () -> Unit,
    onMove: () -> Unit, onDelete: () -> Unit, onDetails: () -> Unit,
) = ActionSheet(
    doc.title, "${formatSize(doc.sizeBytes)} · ${doc.folderName}",
    listOf(
        SheetAction("Open", "doc.richtext", onClick = onOpen),
        SheetAction("Edit", "pencil", onClick = onEdit),
        SheetAction("Rename", "pencil.line", onClick = onRename),
        SheetAction("Share", "square.and.arrow.up", onClick = onShare),
        SheetAction("Move to folder", "folder", onClick = onMove),
        SheetAction("Details", "info.circle", onClick = onDetails),
        SheetAction("Delete", "trash", destructive = true, onClick = onDelete),
    ),
    onDismiss,
)

// ------------------------------------------------------------------------------------------ details

@Composable
fun DetailsSheet(vm: LibraryVm, doc: PdfDoc, onDismiss: () -> Unit, onOpen: () -> Unit, onShare: () -> Unit) {
    val colors = GlasmioTheme.colors
    var info by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var created by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(doc.path) {
        withContext(Dispatchers.IO) {
            created = try {
                val a = Files.readAttributes(File(doc.path).toPath(), BasicFileAttributes::class.java)
                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(a.creationTime().toMillis()))
            } catch (_: Throwable) { null }
            info = PdfOps.details(doc.file)
        }
    }
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    val lastOpened = vm.lastPosition(doc.path)?.lastOpenedMs
    val rows = buildList {
        add("File name" to doc.fileName)
        add("Location" to doc.folderPath)
        add("File size" to "${formatSize(doc.sizeBytes)} (${doc.sizeBytes} bytes)")
        created?.let { add("Created" to it) }
        add("Last modified" to fmt.format(Date(doc.modifiedMs)))
        add("Last opened" to (lastOpened?.let { fmt.format(Date(it)) } ?: "Never"))
        addAll(info)
    }
    GlasmioBottomSheet(onDismissRequest = onDismiss, title = "Details") {
        SheetTitle("Details", doc.title)
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.heightIn(max = 460.dp).padding(horizontal = 16.dp)) {
            item {
                GlasmioGroupedList {
                    rows.forEachIndexed { i, (k, v) ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Text(k, style = IosTypography.subheadline, color = colors.secondaryContent, modifier = Modifier.width(112.dp))
                            Text(v, style = IosTypography.subheadline, color = colors.content, modifier = Modifier.weight(1f))
                        }
                        if (i < rows.lastIndex) Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.separator))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp)) {
            GlasmioButton(onClick = { onDismiss(); onOpen() }, size = GlasmioButtonSize.Large, modifier = Modifier.weight(1f)) {
                Text("Open", color = colors.content, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.width(12.dp))
            GlasmioButton(onClick = { onShare() }, size = GlasmioButtonSize.Large, modifier = Modifier.weight(1f)) {
                Text("Share", color = colors.content, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

// ------------------------------------------------------------------------------------------ dialogs

/** Text prompt in a liquid alert. [password] switches to a masked field. */
@Composable
fun PromptDialog(
    title: String,
    message: String? = null,
    initial: String = "",
    placeholder: String = "",
    confirmLabel: String,
    password: Boolean = false,
    numeric: Boolean = false,
    allowBlank: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    GlasmioAlertDialog(
        onDismissRequest = onDismiss, title = title, message = message,
        buttons = listOf(
            GlasmioAlertButtonSpec("Cancel", onDismiss, GlasmioAlertButtonRole.Cancel),
            GlasmioAlertButtonSpec(confirmLabel, { if (allowBlank || value.text.isNotBlank()) onConfirm(value.text) }, GlasmioAlertButtonRole.Default, enabled = allowBlank || value.text.isNotBlank()),
        ),
    ) {
        GlasmioAlertFieldGroup {
            if (password) GlasmioTextField(
                value = value.text, onValueChange = { value = TextFieldValue(it) }, placeholder = placeholder,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            ) else GlasmioAlertTextField(
                value = value, onValueChange = { value = it }, placeholder = placeholder,
                keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
            )
        }
    }
}

@Composable
fun ConfirmDeleteDialog(count: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    GlasmioAlertDialog(
        onDismissRequest = onDismiss,
        title = if (count == 1) "Delete 1 PDF?" else "Delete $count PDFs?",
        message = "The selected file${if (count == 1) "" else "s"} will be permanently deleted from your device. This can’t be undone.",
        buttons = listOf(
            GlasmioAlertButtonSpec("Cancel", onDismiss, GlasmioAlertButtonRole.Cancel),
            GlasmioAlertButtonSpec("Delete", onConfirm, GlasmioAlertButtonRole.Destructive),
        ),
    )
}

// ------------------------------------------------------------------------------------------ move to folder

@Composable
fun MoveToFolderSheet(
    vm: LibraryVm, paths: List<String>, onDismiss: () -> Unit, onNewFolder: () -> Unit, onMoved: () -> Unit = {},
) {
    val mine = vm.myFolders
    val others = remember(vm.deviceFolders, mine) {
        val mineSet = mine.map { it.absolutePath }.toSet()
        vm.deviceFolders.filter { it.first !in mineSet }
    }
    val counts = remember(vm.docs) { vm.docs.groupingBy { it.folderPath }.eachCount() }
    GlasmioBottomSheet(onDismissRequest = onDismiss, title = "Move to folder") {
        SheetTitle("Move to folder", "${paths.size} PDF${if (paths.size == 1) "" else "s"} will be moved out of their current folder")
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.heightIn(max = 480.dp).padding(horizontal = 16.dp)) {
            item {
                GlasmioGroupedList {
                    GlasmioListRow(title = "New folder…", systemName = "folder.badge.plus", showTopSeparator = false, showDisclosure = false, onClick = { onDismiss(); onNewFolder() })
                }
            }
            if (mine.isNotEmpty()) {
                item { Column { Spacer(Modifier.height(14.dp)); SectionLabel("MY FOLDERS") } }
                item {
                    GlasmioGroupedList {
                        mine.forEachIndexed { i, dir ->
                            GlasmioListRow(
                                title = dir.name, systemName = "folder", detail = "${counts[dir.absolutePath] ?: 0}",
                                showTopSeparator = i > 0, showDisclosure = false,
                                onClick = { onDismiss(); vm.moveDocs(paths, dir); onMoved() },
                            )
                        }
                    }
                }
            }
            if (others.isNotEmpty()) {
                item { Column { Spacer(Modifier.height(14.dp)); SectionLabel("OTHER FOLDERS ON THIS PHONE") } }
                item {
                    GlasmioGroupedList {
                        others.forEachIndexed { i, (path, list) ->
                            GlasmioListRow(
                                title = File(path).name.ifEmpty { path }, systemName = "folder", detail = "${list.size}",
                                showTopSeparator = i > 0, showDisclosure = false,
                                onClick = { onDismiss(); vm.moveDocs(paths, File(path)); onMoved() },
                            )
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

// ------------------------------------------------------------------------------------------ PDF picker (tools, add to folder)

@Composable
fun PdfPickerSheet(
    vm: LibraryVm,
    title: String,
    subtitle: String? = null,
    multi: Boolean,
    minCount: Int = 1,
    doneLabel: String = "Continue",
    exclude: Set<String> = emptySet(),
    onDismiss: () -> Unit,
    onDone: (List<PdfDoc>) -> Unit,
) {
    val colors = GlasmioTheme.colors
    var filter by remember { mutableStateOf("") }
    val picked = remember { mutableStateListOf<String>() }
    val all = remember(vm.docs, vm.sortMode) { vm.sortedDocs.filter { it.path !in exclude } }
    val shown = remember(all, filter) {
        val f = filter.trim().lowercase()
        if (f.isEmpty()) all else all.filter { it.fileName.lowercase().contains(f) || it.folderName.lowercase().contains(f) }
    }
    GlasmioBottomSheet(onDismissRequest = onDismiss, title = title) {
        SheetTitle(title, subtitle ?: if (multi) "Tap to select. The order you tap is the order used." else null)
        Box(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            GlasmioTextField(value = filter, onValueChange = { filter = it }, placeholder = "Filter PDFs")
        }
        if (shown.isEmpty()) {
            StateView("doc.richtext", "No PDFs", "There are no matching PDFs in your library.")
        }
        LazyColumn(Modifier.heightIn(max = 380.dp).padding(horizontal = 16.dp)) {
            items(shown, key = { it.path }) { d ->
                val thumb by rememberThumb(vm, d)
                val idx = picked.indexOf(d.path)
                Row(
                    Modifier.fillMaxWidth().clip(ContinuousRoundedRectangle(14.dp))
                        .clickable {
                            if (!multi) { picked.clear(); picked.add(d.path) }
                            else if (idx >= 0) picked.remove(d.path) else picked.add(d.path)
                        }
                        .padding(vertical = 8.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(40.dp).aspectRatio(0.74f).clip(ContinuousRoundedRectangle(8.dp))) { PdfThumbnail(thumb, Modifier.fillMaxSize(), inset = 2.dp, radius = 2.dp) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(d.title, style = IosTypography.subheadline, fontWeight = FontWeight.SemiBold, color = colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${formatSize(d.sizeBytes)} · ${d.folderName}", style = IosTypography.caption1, color = colors.secondaryContent, maxLines = 1)
                    }
                    Box(
                        Modifier.size(26.dp).clip(CircleShape).background(if (idx >= 0) colors.accent else colors.separator.copy(alpha = 0.5f)),
                        contentAlignment = Alignment.Center,
                    ) { if (idx >= 0) Text(if (multi) "${idx + 1}" else "✓", color = Color.White, style = IosTypography.caption1, fontWeight = FontWeight.Bold) }
                }
            }
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp)) {
            GlasmioButton(
                onClick = {
                    val byPath = all.associateBy { it.path }
                    onDone(picked.mapNotNull { byPath[it] })
                },
                enabled = picked.size >= minCount, size = GlasmioButtonSize.Large, modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (multi && picked.isNotEmpty()) "$doneLabel (${picked.size})" else doneLabel,
                    color = colors.content, fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

