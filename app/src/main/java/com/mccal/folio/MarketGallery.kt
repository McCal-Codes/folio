package com.mccal.folio

import android.graphics.SurfaceTexture
import android.graphics.drawable.AnimatedImageDrawable
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import android.widget.ImageView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.mccal.folio.market.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * A package page's media row, App Store style: pictures and clips side by side, each at its own shape, scrolling
 * sideways. Tapping one opens [MediaViewer], full screen, to swipe through them all.
 *
 * What moves, and when, is decided by [MarketMedia]: a source's media never starts by itself, Folio's own may unless
 * Reduce Motion is on, and anything that is playing has a pause button next to it.
 */
@Composable
internal fun MarketGallery(session: MarketSession, source: Source, items: List<MarketMedia.Item>, height: Dp) {
    var viewing by rememberSaveable { mutableIntStateOf(-1) }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = FolioSpace.COMPACT.dp),
        horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp),
    ) {
        items.forEachIndexed { index, item ->
            GalleryTile(session, source, item, index, items.size, height) { viewing = index }
        }
    }
    if (viewing in items.indices) MediaViewer(session, source, items, viewing) { viewing = -1 }
}

@Composable
private fun itemLabel(item: MarketMedia.Item, index: Int, total: Int): String = when (item) {
    is MarketMedia.Item.Picture -> stringResource(R.string.market_media_picture, index + 1, total)
    is MarketMedia.Item.Video -> pluralStringResource(R.plurals.market_media_video, item.seconds, item.seconds)
}

private fun MarketMedia.Item.posterPath() = when (this) {
    is MarketMedia.Item.Picture -> path
    is MarketMedia.Item.Video -> poster
}

/** Fetches and decodes a picture off the main thread; null until it arrives, and null for good if it can't be had. */
@Composable
private fun rememberLoaded(session: MarketSession, source: Source, path: String): State<MarketImages.Loaded?> {
    val context = LocalContext.current
    return produceState<MarketImages.Loaded?>(null, source.url, path) {
        value = withContext(Dispatchers.IO) { runCatching { MarketImages.load(context, source, session.source::asset, path) }.getOrNull() }
    }
}

/** Whether the screen is showing, so nothing keeps playing behind another app. */
@Composable
private fun rememberResumed(): Boolean {
    val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    return state.isAtLeast(Lifecycle.State.STARTED)
}

/**
 * The picture, still or moving. A moving one shows its first frame until [playing] says go, and its drawable is only
 * decoded (off the main thread) once it has been asked to play.
 */
@Composable
private fun PictureView(loaded: MarketImages.Loaded?, playing: Boolean, modifier: Modifier) {
    val bytes = loaded?.moving
    var started by remember(bytes) { mutableStateOf(false) }
    if (playing) started = true
    val drawable by produceState<AnimatedImageDrawable?>(null, bytes, started) {
        value = if (started && bytes != null) withContext(Dispatchers.Default) { MarketImages.decodeMoving(bytes) } else null
    }
    val moving = drawable
    if (moving != null) {
        DisposableEffect(moving, playing) {
            moving.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
            if (playing) moving.start()
            onDispose { moving.stop() }
        }
        AndroidView(
            factory = { context ->
                ImageView(context).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO // the tile or page says what it is
                    setImageDrawable(moving)
                }
            },
            modifier = modifier,
        )
    } else if (loaded != null) {
        Image(loaded.still, contentDescription = null, contentScale = ContentScale.Fit, modifier = modifier)
    }
}

/** A round control on a picture: the glyph is 22 dp on a dark disc, and the tap is [FolioTouch.MIN] (A11Y-1). */
@Composable
internal fun MediaButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(FolioTouch.MIN.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(36.dp).background(Color.Black.copy(alpha = .6f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun GalleryTile(session: MarketSession, source: Source, item: MarketMedia.Item, index: Int, total: Int, height: Dp, onOpen: () -> Unit) {
    val reduceMotion = LocalReduceMotion.current
    val loaded by rememberLoaded(session, source, item.posterPath())
    val still = loaded?.still
    // Until the picture arrives there is no shape to follow, so the tile holds a phone-shaped space rather than none.
    val ratio = if (still != null && still.width > 0 && still.height > 0) still.width.toFloat() / still.height else 150f / 260f
    var userPlaying by remember(item, reduceMotion) { mutableStateOf(MarketMedia.mayAutoplay(source.kind, reduceMotion)) }
    // The row is not lazy, so a tile scrolled out of view is still composed: it only plays while it is on screen.
    var onScreen by remember { mutableStateOf(true) }
    val windowWidth = LocalWindowInfo.current.containerSize.width
    val resumed = rememberResumed()
    val label = itemLabel(item, index, total)
    Box(
        Modifier.padding(bottom = FolioSpace.COMPACT.dp).height(height).width(height * ratio)
            .clip(RoundedCornerShape(FolioRadius.ROW.dp)).background(Color.White.copy(alpha = .06f))
            .onGloballyPositioned { c -> onScreen = c.isAttached && c.boundsInWindow().let { it.right > 0f && it.left < windowWidth } },
    ) {
        Box(
            Modifier.fillMaxSize().clickable(onClickLabel = stringResource(R.string.market_media_open), role = Role.Button, onClick = onOpen)
                .semantics { contentDescription = label },
        ) {
            PictureView(loaded, playing = userPlaying && onScreen && resumed && item is MarketMedia.Item.Picture, Modifier.fillMaxSize())
            if (item is MarketMedia.Item.Video) PlayBadge(Modifier.align(Alignment.Center))
        }
        if (loaded?.moving != null && item is MarketMedia.Item.Picture) {
            MediaButton(
                if (userPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                stringResource(if (userPlaying) R.string.market_media_pause_animation else R.string.market_media_play_animation),
                Modifier.align(Alignment.BottomEnd).padding(FolioSpace.TINY.dp),
            ) { userPlaying = !userPlaying }
        }
    }
}

/** The glyph on a clip's poster that says it plays. Decorative: the tile around it is the control. */
@Composable
private fun PlayBadge(modifier: Modifier) {
    Box(modifier.size(FolioTouch.MIN.dp).background(Color.Black.copy(alpha = .6f), CircleShape), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(30.dp))
    }
}

/**
 * Every item full screen, swiped through. A dialog, so Back closes it and TalkBack stays inside it; its content keeps out
 * of the system bars and the camera cutout through the safe-drawing insets, on the cover and the inner screen alike. The
 * counter and the close button sit in a row of their own above the media, so nothing overlaps.
 */
@Composable
private fun MediaViewer(session: MarketSession, source: Source, items: List<MarketMedia.Item>, start: Int, onClose: () -> Unit) {
    val pager = rememberPagerState(initialPage = start) { items.size }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = FolioSpace.SMALL.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.market_media_position, pager.currentPage + 1, items.size),
                    color = Color.White.copy(alpha = .85f), fontSize = FolioType.FOOTNOTE.sp,
                    modifier = Modifier.weight(1f).padding(start = FolioSpace.SMALL.dp).semantics { liveRegion = LiveRegionMode.Polite },
                )
                MediaButton(Icons.Rounded.Close, stringResource(R.string.close), Modifier, onClose)
            }
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), key = { it }) { page ->
                val item = items[page]
                val label = itemLabel(item, page, items.size)
                when (item) {
                    is MarketMedia.Item.Picture -> ViewerPicture(session, source, item, label, active = page == pager.currentPage)
                    is MarketMedia.Item.Video -> ViewerVideo(session, source, item, label, active = page == pager.currentPage)
                }
            }
        }
    }
}

@Composable
private fun ViewerPicture(session: MarketSession, source: Source, item: MarketMedia.Item.Picture, label: String, active: Boolean) {
    val reduceMotion = LocalReduceMotion.current
    val loaded by rememberLoaded(session, source, item.path)
    var userPlaying by remember(item, reduceMotion) { mutableStateOf(MarketMedia.mayAutoplay(source.kind, reduceMotion)) }
    val resumed = rememberResumed()
    Box(Modifier.fillMaxSize().padding(FolioSpace.SMALL.dp).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        PictureView(loaded, playing = userPlaying && active && resumed, Modifier.fillMaxSize())
        if (loaded?.moving != null) {
            MediaButton(
                if (userPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                stringResource(if (userPlaying) R.string.market_media_pause_animation else R.string.market_media_play_animation),
                Modifier.align(Alignment.BottomEnd),
            ) { userPlaying = !userPlaying }
        }
    }
}

private enum class VideoPhase { Idle, Loading, Failed, Ready }

/**
 * A clip: the poster and a play button until the person taps play, then the download (the first time only), then the
 * player, muted. The player is released when the page leaves the screen or the app is stopped, and a clip is never
 * fetched before play is tapped.
 */
@Composable
private fun ViewerVideo(session: MarketSession, source: Source, item: MarketMedia.Item.Video, label: String, active: Boolean) {
    val context = LocalContext.current
    val poster by rememberLoaded(session, source, item.poster)
    val showing = active && rememberResumed()
    var phase by remember(item.video) { mutableStateOf(VideoPhase.Idle) }
    var file by remember(item.video) { mutableStateOf<File?>(null) }
    var playing by remember(item.video) { mutableStateOf(false) }
    var rendered by remember(item.video) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // Leaving the screen pauses; the player below is only composed while showing, so it is released too.
    LaunchedEffect(showing) { if (!showing) { playing = false; rendered = false } }
    fun play() {
        when {
            file != null -> playing = true
            phase != VideoPhase.Loading -> {
                phase = VideoPhase.Loading
                scope.launch {
                    val fetched = withContext(Dispatchers.IO) { runCatching { MarketImages.fetchVideo(context, source, item.video) }.getOrNull() }
                    if (fetched == null) phase = VideoPhase.Failed else { file = fetched; phase = VideoPhase.Ready; playing = true }
                }
            }
        }
    }
    Box(Modifier.fillMaxSize().padding(FolioSpace.SMALL.dp).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        val current = file
        if (current != null && showing) {
            VideoSurface(
                current, playing, Modifier.fillMaxSize(),
                onRendered = { rendered = true }, onEnded = { playing = false },
                onFailed = { file = null; phase = VideoPhase.Failed; playing = false; rendered = false },
            )
        }
        if (!(rendered && current != null && showing)) PictureView(poster, playing = false, Modifier.fillMaxSize())
        Column(Modifier.align(Alignment.BottomCenter), horizontalAlignment = Alignment.CenterHorizontally) {
            when (phase) {
                VideoPhase.Loading -> Text(
                    stringResource(R.string.market_media_downloading), color = Color.White, fontSize = FolioType.SUBHEAD.sp,
                    modifier = Modifier.padding(FolioSpace.MEDIUM.dp).semantics { liveRegion = LiveRegionMode.Polite },
                )
                else -> {
                    if (phase == VideoPhase.Failed) Text(
                        stringResource(R.string.market_media_video_failed), color = Color.White, fontSize = FolioType.SUBHEAD.sp,
                        modifier = Modifier.padding(horizontal = FolioSpace.MEDIUM.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    MediaButton(
                        if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        stringResource(if (playing) R.string.market_media_pause_video else R.string.market_media_play_video),
                    ) { if (playing) playing = false else play() }
                }
            }
        }
    }
}

/**
 * As large as the space allows at [ratio], and never larger. Not fillMaxWidth first: that fixes the width, so a tall clip
 * ran over the counter, Close and the play button (found on the Fold's cover, 15 Dec 2026).
 */
internal fun Modifier.fitsInside(ratio: Float): Modifier = aspectRatio(ratio)

/**
 * Android's own player on a texture, always muted. Prepared on its own thread; a file over the size or length limits is
 * refused once its real length is known. Released when this leaves the screen.
 */
@Composable
private fun VideoSurface(
    file: File, playing: Boolean, modifier: Modifier,
    onRendered: () -> Unit, onEnded: () -> Unit, onFailed: () -> Unit,
) {
    var ratio by remember(file) { mutableFloatStateOf(16f / 9f) }
    var prepared by remember(file) { mutableStateOf(false) }
    val player = remember(file) { MediaPlayer().apply { setVolume(0f, 0f); isLooping = false } }
    val rendered by rememberUpdatedState(onRendered)
    val ended by rememberUpdatedState(onEnded)
    val failed by rememberUpdatedState(onFailed)
    DisposableEffect(player) { onDispose { runCatching { player.release() } } }
    LaunchedEffect(prepared, playing) {
        if (prepared) runCatching { if (playing) player.start() else if (player.isPlaying) player.pause() }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { context ->
                TextureView(context).apply {
                    importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        private var surface: Surface? = null
                        override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                            surface = Surface(texture).also(player::setSurface)
                            try {
                                player.setDataSource(file.path)
                                player.setOnPreparedListener { mp ->
                                    if (!MarketMedia.videoFitsLimits(file.length().toInt(), mp.duration)) failed()
                                    else {
                                        if (mp.videoWidth > 0 && mp.videoHeight > 0) ratio = mp.videoWidth.toFloat() / mp.videoHeight
                                        prepared = true
                                    }
                                }
                                player.setOnCompletionListener { runCatching { it.seekTo(0) }; ended() }
                                player.setOnInfoListener { _, what, _ ->
                                    if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) rendered()
                                    false
                                }
                                player.setOnErrorListener { _, _, _ -> failed(); true }
                                player.prepareAsync()
                            } catch (e: Exception) {
                                failed()
                            }
                        }
                        override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
                        override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                            runCatching { player.setSurface(null) }
                            surface?.release()
                            surface = null
                            return true
                        }
                        override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
                    }
                }
            },
            modifier = Modifier.fitsInside(ratio),
        )
    }
}
