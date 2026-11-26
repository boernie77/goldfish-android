package com.goldfish.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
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
                AsyncImage(
                    model = fileUrl(images[page]),
                    contentDescription = images[page].title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { controlsVisible = !controlsVisible }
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
