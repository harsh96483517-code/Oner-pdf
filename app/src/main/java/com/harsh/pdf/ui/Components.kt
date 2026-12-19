@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.harsh.pdf.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.harsh.pdf.Banner
import com.harsh.pdf.LibraryVm
import com.harsh.pdf.data.PdfDoc
import com.harsh.pdf.data.Thumb
import com.harsh.pdf.data.ThumbState
import com.harsh.pdf.data.formatSize
import com.kyant.capsule.ContinuousRoundedRectangle
import com.kyant.shapes.Capsule
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.core.systemGray5
import io.github.neoruaa.glasmio.glass.GlassSurface
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.GlasmioButton
import io.github.neoruaa.glasmio.ui.GlasmioButtonSize
import kotlinx.coroutines.delay

val PdfRed = Color(0xFFFF453A)

fun relTime(ms: Long): String {
    val d = System.currentTimeMillis() - ms
    val m = d / 60_000
    return when {
        m < 1 -> "just now"
        m < 60 -> "$m min ago"
        m < 60 * 24 -> "${m / 60} h ago"
        m < 60 * 24 * 7 -> "${m / (60 * 24)} d ago"
        else -> java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(ms))
    }
}

@Composable
fun rememberThumb(vm: LibraryVm, doc: PdfDoc): State<Thumb?> {
    val w = vm.prefs.thumbWidth
    return produceState<Thumb?>(vm.thumbs.peek(doc, w), doc.path, doc.modifiedMs, doc.sizeBytes, w) {
        if (value == null) value = vm.thumbs.load(doc, w)
    }
}

/**
 * The first page of a PDF, always shown completely (never cropped): the page keeps its own aspect ratio, is centred
 * on a soft tile, and gets a hairline border instead of a heavy shadow (cheaper while scrolling).
 */
@Composable
fun PdfThumbnail(thumb: Thumb?, modifier: Modifier = Modifier, inset: androidx.compose.ui.unit.Dp = 10.dp, radius: androidx.compose.ui.unit.Dp = 4.dp) {
    val colors = GlasmioTheme.colors
    Box(modifier.background(colors.systemGray5), contentAlignment = Alignment.Center) {
        val bmp = thumb?.bitmap
        val pageShape = androidx.compose.foundation.shape.RoundedCornerShape(radius)
        when {
            bmp != null -> Image(
                bitmap = bmp.asImageBitmap(), contentDescription = null, contentScale = ContentScale.FillBounds,
                modifier = Modifier.padding(inset).aspectRatio(bmp.width.toFloat() / bmp.height.toFloat())
                    .clip(pageShape).border(0.5.dp, colors.separator, pageShape),
            )
            thumb?.state == ThumbState.Encrypted -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                SfIcon("lock.fill", "Password protected", tint = colors.secondaryContent, size = 28.dp)
                Spacer(Modifier.height(4.dp))
                Text("Protected", style = IosTypography.caption2, color = colors.secondaryContent)
            }
            thumb?.state == ThumbState.Error -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                SfIcon("exclamationmark.triangle", "Cannot preview", tint = colors.secondaryContent, size = 26.dp)
            }
            else -> {
                val t = rememberInfiniteTransition(label = "shimmer")
                val a by t.animateFloat(
                    0.25f, 0.7f,
                    infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse), label = "a",
                )
                Box(
                    Modifier.padding(inset).aspectRatio(0.707f).clip(pageShape)
                        .graphicsLayer { alpha = a }.background(colors.separator),
                )
            }
        }
    }
}

@Composable
fun PdfBadge(modifier: Modifier = Modifier) {
    Box(
        modifier.clip(Capsule()).background(PdfRed).padding(horizontal = 6.dp, vertical = 1.dp),
    ) { Text("PDF", color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold) }
}

@Composable
fun SelectBadge(selected: Boolean, modifier: Modifier = Modifier) {
    val colors = GlasmioTheme.colors
    val fill by animateFloatAsState(if (selected) 1f else 0f, spring(0.55f, Spring.StiffnessMedium), label = "badge")
    Box(
        modifier.size(26.dp).clip(CircleShape)
            .background(if (selected) colors.accent else Color.Black.copy(alpha = 0.28f))
            .border(1.6.dp, Color.White.copy(alpha = 0.95f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) SfIcon(
            "checkmark", "Selected", tint = Color.White, size = 14.dp,
            modifier = Modifier.graphicsLayer { scaleX = fill; scaleY = fill },
        )
    }
}

private fun metaLine(vm: LibraryVm, doc: PdfDoc, thumb: Thumb?, pages: Int?): String {
    val parts = ArrayList<String>(2)
    if (vm.prefs.showPages) parts.add(
        when {
            thumb?.state == ThumbState.Encrypted -> "Protected"
            pages != null -> "$pages page${if (pages == 1) "" else "s"}"
            else -> "… pages"
        }
    )
    if (vm.prefs.showSize) parts.add(formatSize(doc.sizeBytes))
    return parts.joinToString(" · ")
}

@Composable
fun PdfCard(
    vm: LibraryVm,
    doc: PdfDoc,
    selecting: Boolean,
    selected: Boolean,
    openedAt: Long?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GlasmioTheme.colors
    val thumb by rememberThumb(vm, doc)
    val pages = thumb?.pages?.takeIf { it > 0 } ?: vm.thumbs.cachedPages(doc)
    val press by animateFloatAsState(if (selected) 0.94f else 1f, spring(0.65f, Spring.StiffnessMedium), label = "sel")
    val tile = ContinuousRoundedRectangle(20.dp)

    Column(
        modifier
            .graphicsLayer { scaleX = press; scaleY = press }
            .clip(ContinuousRoundedRectangle(22.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.76f).clip(tile)) {
            PdfThumbnail(thumb, Modifier.fillMaxSize())
            if (selected) Box(
                Modifier.fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color.White.copy(0.26f), colors.accent.copy(0.20f))))
                    .border(2.5.dp, colors.accent, tile),
            )
            androidx.compose.animation.AnimatedVisibility(
                visible = selecting, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                enter = scaleIn(spring(0.6f)) + fadeIn(), exit = scaleOut() + fadeOut(),
            ) { SelectBadge(selected) }
        }
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    doc.title, style = IosTypography.subheadline, fontWeight = FontWeight.SemiBold, color = colors.content,
                    maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                    PdfBadge()
                    val meta = metaLine(vm, doc, thumb, pages)
                    if (meta.isNotEmpty()) Text(
                        meta, style = IosTypography.caption1, color = colors.secondaryContent, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp),
                    )
                }
                if (openedAt != null && vm.prefs.showOpened) {
                    Text("Opened ${relTime(openedAt)}", style = IosTypography.caption2, color = colors.tertiaryContent, maxLines = 1)
                }
            }
            if (!selecting) Box(
                Modifier.size(34.dp).clip(CircleShape).clickable(onClick = onMenu),
                contentAlignment = Alignment.Center,
            ) { SfIcon("ellipsis", "More options", tint = colors.secondaryContent, size = 18.dp) }
        }
    }
}

@Composable
fun PdfRow(
    vm: LibraryVm,
    doc: PdfDoc,
    selecting: Boolean,
    selected: Boolean,
    subtitleExtra: String?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GlasmioTheme.colors
    val thumb by rememberThumb(vm, doc)
    val pages = thumb?.pages?.takeIf { it > 0 } ?: vm.thumbs.cachedPages(doc)
    val shape = ContinuousRoundedRectangle(18.dp)
    Row(
        modifier.fillMaxWidth().clip(shape)
            .background(if (selected) colors.accent.copy(alpha = 0.14f) else colors.elevatedBackground)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(60.dp).aspectRatio(0.76f).clip(ContinuousRoundedRectangle(10.dp))) {
            PdfThumbnail(thumb, Modifier.fillMaxSize(), inset = 4.dp, radius = 2.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(doc.title, style = IosTypography.body, fontWeight = FontWeight.SemiBold, color = colors.content, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                PdfBadge()
                val meta = metaLine(vm, doc, thumb, pages) + (subtitleExtra?.let { " · $it" } ?: "")
                Text(meta, style = IosTypography.footnote, color = colors.secondaryContent, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
            }
        }
        Spacer(Modifier.width(8.dp))
        if (selecting) SelectBadge(selected)
        else Box(
            Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onMenu),
            contentAlignment = Alignment.Center,
        ) { SfIcon("ellipsis", "More options", tint = colors.secondaryContent, size = 20.dp) }
    }
}

/** Large friendly state: icon, message and up to two actions. */
@Composable
fun StateView(
    symbol: String,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    primaryLabel: String? = null,
    onPrimary: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    loading: Boolean = false,
) {
    val colors = GlasmioTheme.colors
    Column(
        modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(92.dp).clip(CircleShape)
                .background(Brush.verticalGradient(listOf(colors.accent.copy(alpha = 0.22f), colors.accent.copy(alpha = 0.06f))))
                .border(1.dp, colors.accent.copy(alpha = 0.25f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { SfIcon(symbol, null, tint = colors.accent, size = 42.dp) }
        Spacer(Modifier.height(18.dp))
        Text(title, style = IosTypography.title2, fontWeight = FontWeight.Bold, color = colors.content, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(message, style = IosTypography.subheadline, color = colors.secondaryContent, textAlign = TextAlign.Center)
        if (loading) {
            Spacer(Modifier.height(18.dp))
            io.github.neoruaa.glasmio.scaffold.GlasmioProgressIndicator()
        }
        if (primaryLabel != null && onPrimary != null) {
            Spacer(Modifier.height(22.dp))
            GlasmioButton(onClick = onPrimary, size = GlasmioButtonSize.Large, modifier = Modifier.fillMaxWidth()) {
                Text(primaryLabel, color = colors.content, fontWeight = FontWeight.SemiBold)
            }
        }
        if (secondaryLabel != null && onSecondary != null) {
            Spacer(Modifier.height(10.dp))
            GlasmioButton(onClick = onSecondary, size = GlasmioButtonSize.Medium) {
                Text(secondaryLabel, color = colors.content)
            }
        }
    }
}

@Composable
fun HarshLogo(size: androidx.compose.ui.unit.Dp = 30.dp) {
    Image(
        painter = androidx.compose.ui.res.painterResource(com.harsh.pdf.R.drawable.harsh_logo),
        contentDescription = "HARSH PDF", modifier = Modifier.size(size),
    )
}

/** Glass message capsule shown at the top (success / error). */
@Composable
fun BoxScope.GlassBanner(banner: Banner?, onDismiss: (Long) -> Unit) {
    val colors = GlasmioTheme.colors
    var last by remember { mutableStateOf<Banner?>(null) }
    if (banner != null) last = banner
    LaunchedEffect(banner?.id) {
        val b = banner ?: return@LaunchedEffect
        delay(if (b.action != null) 5500L else 3000L)
        onDismiss(b.id)
    }
    AnimatedVisibility(
        visible = banner != null,
        modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 8.dp),
        enter = slideInVertically(spring(0.7f, Spring.StiffnessMediumLow)) { -it * 2 } + fadeIn(),
        exit = slideOutVertically { -it * 2 } + fadeOut(),
    ) {
        val b = last
        if (b != null) GlassSurface(shape = Capsule(), modifier = Modifier.padding(horizontal = 20.dp)) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                SfIcon(
                    if (b.isError) "exclamationmark.triangle" else "checkmark.circle.fill", null, size = 20.dp,
                    tint = if (b.isError) colors.destructive else Color(0xFF34C759),
                )
                Spacer(Modifier.width(10.dp))
                Text(b.text, style = IosTypography.subheadline, color = colors.content, maxLines = 3, modifier = Modifier.weight(1f, fill = false))
                if (b.action != null && b.actionLabel != null) {
                    Spacer(Modifier.width(12.dp))
                    Text(
                        b.actionLabel, color = colors.accent, fontWeight = FontWeight.SemiBold, style = IosTypography.subheadline,
                        modifier = Modifier.clickable(remember { MutableInteractionSource() }, null) { b.action.invoke(); onDismiss(b.id) },
                    )
                }
            }
        }
    }
}

/** Busy overlay that blocks touches while a long operation runs. */
@Composable
fun BoxScope.BusyOverlay(text: String?) {
    val colors = GlasmioTheme.colors
    AnimatedVisibility(visible = text != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f))
                .clickable(remember { MutableInteractionSource() }, null) { },
            contentAlignment = Alignment.Center,
        ) {
            GlassSurface(shape = ContinuousRoundedRectangle(26.dp)) {
                Column(Modifier.padding(horizontal = 28.dp, vertical = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    io.github.neoruaa.glasmio.scaffold.GlasmioProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text(text ?: "", style = IosTypography.subheadline, color = colors.content)
                }
            }
        }
    }
}
