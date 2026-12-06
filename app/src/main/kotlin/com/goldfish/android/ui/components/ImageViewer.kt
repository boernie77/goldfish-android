package com.goldfish.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.goldfish.android.data.model.ImageItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Sekunden je Bild in der Diashow (wie im Browser imageviewer.js). */
private const val SLIDESHOW_MS = 5_000L

/**
 * Vollbild-Bildbetrachter fuer Bilder-Bibliotheken (Server 1.6.12+) —
 * Pendant zu imageviewer.js im Browser: Wischen/Pfeiltasten blaettern,
 * ▶ startet die Diashow (5 s je Bild, am Ende wieder von vorn), Tippen
 * blendet die Leiste ein/aus. D-Pad: links/rechts blaettern, OK/Play =
 * Diashow an/aus, Zurueck schliesst.
 */
@Composable
fun ImageViewerDialog(
    images: List<ImageItem>,
    startIndex: Int,
    fileUrl: (ImageItem) -> String,
    onDismiss: () -> Unit,
    autoStartSlideshow: Boolean = false
) {
    if (images.isEmpty()) return
    val pager = rememberPagerState(initialPage = startIndex.coerceIn(0, images.lastIndex)) { images.size }
    var playing by remember { mutableStateOf(autoStartSlideshow) }
    var controlsVisible by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }

    fun go(delta: Int) {
        val next = (pager.currentPage + delta + images.size) % images.size
        scope.launch { pager.animateScrollToPage(next) }
    }

    // Diashow: nach jedem Seitenwechsel neu starten, damit manuelles Blaettern
    // den Takt zuruecksetzt.
    LaunchedEffect(playing, pager.currentPage) {
        if (!playing) return@LaunchedEffect
        delay(SLIDESHOW_MS)
        go(1)
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .focusRequester(focus)
                .focusable()
                .onKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (ev.key) {
                        Key.DirectionLeft, Key.MediaPrevious, Key.MediaRewind -> { go(-1); true }
                        Key.DirectionRight, Key.MediaNext, Key.MediaFastForward -> { go(1); true }
                        Key.DirectionCenter, Key.Enter, Key.Spacebar, Key.MediaPlayPause,
                        Key.MediaPlay, Key.MediaPause -> { playing = !playing; controlsVisible = true; true }
                        Key.DirectionUp, Key.DirectionDown -> { controlsVisible = !controlsVisible; true }
                        else -> false
                    }
                }
        ) {
            HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
                ZoomableImagePage(
                    url = fileUrl(images[page]),
                    title = images[page].title,
                    isCurrent = page == pager.currentPage,
                    onTap = { controlsVisible = !controlsVisible }
                )
            }
            if (controlsVisible) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(Color(0x99000000))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Schließen", tint = Color.White)
                    }
                    val current = images[pager.currentPage]
                    Text(
                        text = "${pager.currentPage + 1} / ${images.size} · ${current.title}",
                        color = Color.White,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { go(-1) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Vorheriges Bild", tint = Color.White)
                    }
                    IconButton(onClick = { go(1) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Nächstes Bild", tint = Color.White)
                    }
                    IconButton(onClick = { playing = !playing }) {
                        Icon(
                            if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (playing) "Diashow anhalten" else "Diashow starten",
                            tint = Color.White
                        )
                    }
                }
            }
        }
    }
}

/** Höchstzoom einer Bildseite (8× reicht bei Handy-Displays bis zur Originalgröße großer Fotos). */
private const val MAX_ZOOM = 8f

/**
 * Eine Bildseite mit Zoom: Pinch, Doppeltippen (2,5× auf die Tippstelle bzw. zurück),
 * Ziehen verschiebt das gezoomte Bild. Nur wenn gezoomt (oder mit zwei Fingern) werden
 * die Gesten verbraucht — sonst blättert der Pager weiter per Wischen.
 */
@Composable
private fun ZoomableImagePage(url: String, title: String, isCurrent: Boolean, onTap: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }

    // Beim Wegblättern zurücksetzen, damit das Bild beim Zurückkommen wieder eingepasst ist.
    LaunchedEffect(isCurrent) {
        if (!isCurrent) { scale = 1f; offset = Offset.Zero }
    }

    fun clamp(o: Offset, s: Float): Offset {
        val maxX = size.width * (s - 1f) / 2f
        val maxY = size.height * (s - 1f) / 2f
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { size = it }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { pos ->
                        if (scale > 1.01f) {
                            scale = 1f; offset = Offset.Zero
                        } else {
                            val s2 = 2.5f
                            val center = Offset(size.width / 2f, size.height / 2f)
                            scale = s2
                            offset = clamp((center - pos) * (s2 - 1f) + Offset.Zero, s2)
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val zoom = event.calculateZoom()
                        val pan = event.calculatePan()
                        if (scale > 1.01f || event.changes.size > 1) {
                            val s2 = (scale * zoom).coerceIn(1f, MAX_ZOOM)
                            scale = s2
                            offset = if (s2 <= 1.01f) Offset.Zero else clamp(offset + pan, s2)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            }
    ) {
        AsyncImage(
            model = url,
            contentDescription = title,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )
    }
}
