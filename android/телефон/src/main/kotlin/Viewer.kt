package work.maister.polka.local

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.compose.PlayerSurface
import coil3.compose.AsyncImage
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownTypography
import java.nio.charset.Charset
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState
import me.saket.telephoto.zoomable.ZoomSpec

private val direct = setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "avif", "bmp")

@Composable
fun Viewer(v: Viewing, places: Places, b: Browser, closed: () -> Unit) {
    val c = LocalContext.current
    val pager = rememberPagerState(v.start) { v.items.size }
    val cur = v.items[pager.currentPage]
    val p = remember { Animatable(0f) }
    val pull = remember { Animatable(0f) }
    var leaving by remember { mutableStateOf(false) }
    var chrome by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    val play = remember {
        ExoPlayer.Builder(c)
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(15_000, 60_000, 250, 600).build())
            .setHandleAudioBecomingNoisy(true).setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT, true).build()
    }
    DisposableEffect(Unit) { onDispose { v.at = play.currentPosition; play.release() } }
    LifecycleStartEffect(Unit) { onStopOrDispose { play.pause() } }

    LaunchedEffect(Unit) { places.lifted = cur.addr; p.animateTo(1f, spring(.88f, 420f)) }
    LaunchedEffect(pager.currentPage) { if (p.value == 1f) places.lifted = cur.addr }
    LaunchedEffect(pager.settledPage) {
        val i = v.items[pager.settledPage]
        play.stop(); play.clearMediaItems()
        val from = if (v.start == pager.settledPage) v.at else 0
        v.start = pager.settledPage; v.at = 0
        if (i.e.kind == Kind.VIDEO || i.e.kind == Kind.AUDIO) {
            val file=withContext(Dispatchers.IO){runCatching{LocalFiles.file(i.addr)}.getOrNull()}
            if(file!=null){play.setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(file)),from);play.prepare();play.play()}
        }
    }
    fun close() { if (!leaving) scope.launch { leaving = true; play.pause(); places.lifted = cur.addr; p.animateTo(0f, spring(.92f, 480f)); closed() } }
    BackHandler { close() }

    val thumb = rememberAsyncImagePainter(thumbRequest(cur.addr, cur.e))
    val hero by remember { derivedStateOf { leaving || p.value < 1f } }

    Box(Modifier.fillMaxSize()
        .drawBehind { drawRect(Color.Black, alpha = (p.value * (1f - abs(pull.value) / 1400f)).coerceIn(0f, 1f)) }
        .draggable(rememberDraggableState { d -> scope.launch { pull.snapTo(pull.value + d) } }, Orientation.Vertical, !leaving,
            onDragStopped = { vel -> if (abs(pull.value) > 260 || abs(vel) > 2200) close() else pull.animateTo(0f, spring(.8f, 500f)) })) {
        HorizontalPager(pager, Modifier.fillMaxSize().graphicsLayer {
            alpha = if (hero) 0f else 1f
            translationY = pull.value; val k = 1f - (abs(pull.value) / 4200f).coerceAtMost(.25f); scaleX = k; scaleY = k
        }, pageSpacing = 16.dp, userScrollEnabled = !leaving) { n ->
            val i = v.items[n]
            if (i.e.kind == Kind.IMAGE) Picture(i) { chrome = !chrome }
            else Film(i, if (pager.settledPage == n) play else null) { chrome = !chrome }
        }
        // Пока картинка летит между миниатюрой и экраном, её рисует один этот слой.
        if (hero) Box(Modifier.fillMaxSize()) {
            val src = places.at[cur.addr]?.takeIf { it.isAttached }?.boundsInRoot()?.takeIf { it.width > 1 && it.height > 1 }
            Image(thumb, null, Modifier.layout { m, k ->
                val full = Size(k.maxWidth.toFloat(), k.maxHeight.toFloat())
                val z = thumb.intrinsicSize.takeIf { it.isSpecified && it.width > 0 } ?: Size(1f, 1f)
                val s = minOf(full.width / z.width, full.height / z.height) * (1f - (abs(pull.value) / 4200f).coerceAtMost(.25f))
                val fit = Rect(Offset((full.width - z.width * s) / 2, (full.height - z.height * s) / 2 + pull.value), Size(z.width * s, z.height * s))
                val r = lerp(src ?: Rect(fit.center, fit.minDimension * .42f), fit, p.value)
                val o = m.measure(Constraints.fixed(r.width.roundToInt().coerceAtLeast(1), r.height.roundToInt().coerceAtLeast(1)))
                layout(k.maxWidth, k.maxHeight) { o.place(r.left.roundToInt(), r.top.roundToInt()) }
            }.graphicsLayer { alpha = if (src == null) p.value.coerceIn(0f, 1f) else 1f; clip = true; shape = RoundedCornerShape((12 * (1 - p.value.coerceIn(0f, 1f))).dp) }, contentScale = ContentScale.Crop)
        }
        AnimatedVisibility(chrome && !leaving && !hero, Modifier.fillMaxSize(), fadeIn(tween(160)), fadeOut(tween(120))) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - (abs(pull.value) / 300f).coerceAtMost(1f) }) {
                Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(.72f), Color.Transparent))).statusBarsPadding().padding(4.dp, 2.dp, 4.dp, 24.dp), verticalAlignment = Alignment.CenterVertically) {
                    Press(Icons.back, "Назад", Color.White) { close() }
                    Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                        Text(cur.e.name, color = Color.White, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                        Text("${size(cur.e.size)} · ${moment(cur.e.mtime).removePrefix("сегодня, ")}", color = Color.White.copy(.7f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Press(Icons.outside, "Открыть в другом приложении", Color.White) { runCatching { openElsewhere(c, cur.addr, cur.e.name) } }
                    Press(Icons.share, "Послать", Color.White) { shareOut(c, listOf(cur.addr to cur.e)) }
                    Press(Icons.trash, "В корзину", Color.White) { b.trash(mapOf(cur.addr to cur.e)); close() }
                }
                if (cur.e.kind != Kind.IMAGE) Controls(play, Modifier.align(Alignment.BottomCenter)) { chrome = false }
            }
        }
    }
}

@Composable
private fun Picture(i: Item, tap: () -> Unit) {
    val c = LocalContext.current
    val z = rememberZoomableImageState(rememberZoomableState(ZoomSpec(maxZoomFactor = 6f)))
    val solid = i.e.ext.lowercase() in setOf("jpg", "jpeg", "heic", "heif", "bmp")
    val whole = i.e.ext.lowercase() in direct && i.e.size < 80_000_000
    val file=localImageFile(i.addr,i.e)
    val model=remember(i.addr,i.e.mtime,file){ImageRequest.Builder(c).data(file).build()}
    Box(Modifier.fillMaxSize()) {
        // «Показан» библиотека говорит раньше, чем большой снимок дорисован, — без подложки мелькала бы чернота.
        // Под прозрачными форматами подложка просвечивала бы, их она не ждёт.
        val under by remember { derivedStateOf { !z.isImageDisplayed || (solid && (z.zoomableState.zoomFraction ?: 0f) < .01f) } }
        if (under) AsyncImage(thumbRequest(i.addr, i.e), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        ZoomableAsyncImage(model, i.e.name, Modifier.fillMaxSize(), state = z, onClick = { tap() })
    }
}

@Composable
private fun Film(i: Item, play: Player?, tap: () -> Unit) {
    var shape by remember { mutableStateOf<VideoSize?>(null) }
    var drawn by remember { mutableStateOf(false) }
    DisposableEffect(play) {
        val l = object : Player.Listener {
            override fun onVideoSizeChanged(s: VideoSize) { if (s.width > 0) shape = s }
            override fun onRenderedFirstFrame() { drawn = true }
        }
        play?.addListener(l); if (play == null) drawn = false
        onDispose { play?.removeListener(l) }
    }
    Box(Modifier.fillMaxSize().pointerInput(play) {
        detectTapGestures(onDoubleTap = { o -> play?.let { if (o.x < size.width / 2) it.seekTo((it.currentPosition - 10_000).coerceAtLeast(0)) else it.seekTo(it.currentPosition + 10_000) } }, onTap = { tap() })
    }, Alignment.Center) {
        if (i.e.kind == Kind.VIDEO && play != null) PlayerSurface(play, Modifier.fillMaxSize().wrapContentSize().aspectRatio(shape?.let { it.width * it.pixelWidthHeightRatio / it.height } ?: 1.777f))
        if (!drawn) AsyncImage(thumbRequest(i.addr, i.e), null, if (i.e.kind == Kind.AUDIO) Modifier.size(280.dp).clip(RoundedCornerShape(24.dp)) else Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    }
}

@Composable
private fun Controls(play: Player, m: Modifier, hide: () -> Unit) {
    val t = LocalTones.current
    var at by remember { mutableLongStateOf(0) }
    var len by remember { mutableLongStateOf(0) }
    var on by remember { mutableStateOf(play.playWhenReady) }
    var held by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(play) { while (true) { at = play.currentPosition; len = play.duration.coerceAtLeast(0); on = play.playWhenReady && play.playbackState != Player.STATE_ENDED; delay(200) } }
    LaunchedEffect(on, held) { if (on && held == null && play.videoSize.width > 0) { delay(2800); hide() } }
    fun clock(ms: Long): String { val s = ms / 1000; return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }
    Row(m.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(.78f)))).navigationBarsPadding().padding(8.dp, 28.dp, 20.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Press(if (on) Icons.pause else Icons.play, if (on) "Пауза" else "Играть", Color.White) {
            if (on) play.pause() else { if (play.playbackState == Player.STATE_ENDED) play.seekTo(0); play.play() }; on = !on
        }
        val x = held ?: if (len > 0) at.toFloat() / len else 0f
        Text(clock((x * len).toLong()), color = Color.White, fontSize = 13.sp)
        Slider(x, { held = it }, Modifier.weight(1f).padding(horizontal = 10.dp), onValueChangeFinished = { held?.let { play.seekTo((it * len).toLong()); at = (it * len).toLong() }; held = null },
            colors = SliderDefaults.colors(thumbColor = t.accent, activeTrackColor = t.accent, inactiveTrackColor = Color.White.copy(.25f)))
        Text(clock(len), color = Color.White.copy(.7f), fontSize = 13.sp)
    }
}

/** Чтение: заметки с разметкой, код и списки построчно, веб-страницы как страницы. */
@Composable
fun Reader(item: Item?, close: () -> Unit) {
    val t = LocalTones.current
    val c = LocalContext.current
    var last by remember { mutableStateOf<Item?>(null) }
    if (item != null) last = item
    BackHandler(item != null, close)
    AnimatedVisibility(item != null, Modifier.fillMaxSize(), slideInVertically(spring(.9f, 420f)) { it / 6 } + fadeIn(tween(160)), slideOutVertically(tween(200)) { it / 6 } + fadeOut(tween(160))) {
        val i = last ?: return@AnimatedVisibility
        var text by remember(i) { mutableStateOf<String?>(null) }
        var cut by remember(i) { mutableStateOf(false) }
        var bad by remember(i) { mutableStateOf<String?>(null) }
        LaunchedEffect(i) {
            if (i.e.kind == Kind.WEB) { text = ""; return@LaunchedEffect }
            try {
                val max = 3_000_000L
                text = withContext(Dispatchers.IO) { LocalFiles.file(i.addr).inputStream().use { it.readNBytes(max.toInt()) } }.let { b -> withContext(Dispatchers.Default) { decode(b) } }
                cut = i.e.size > max
            } catch (e: java.io.IOException) { bad = if (e is Refused) e.message else "Файл недоступен" }
        }
        Column(Modifier.fillMaxSize().background(t.ground).pointerInput(Unit) { detectTapGestures {} }.statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(4.dp, 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Press(Icons.back, "Назад", act = close)
                Text(i.e.name, Modifier.weight(1f).padding(horizontal = 4.dp), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                Press(Icons.outside, "Открыть в другом приложении") { runCatching { openElsewhere(c, i.addr, i.e.name) } }
                Press(Icons.share, "Послать") { shareOut(c, listOf(i.addr to i.e)) }
            }
            val body = text
            when {
                bad != null -> Text(bad!!, Modifier.padding(Edge), color = t.bad)
                body == null -> LinearProgressIndicator(Modifier.fillMaxWidth(), color = t.accent, trackColor = t.raised)
                i.e.kind == Kind.WEB -> Page(i.addr)
                i.e.ext.equals("md", true) -> SelectionContainer { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Edge).padding(bottom = 48.dp).navigationBarsPadding()) { Markdown(body, typography = markdownTypography(h1 = head(25), h2 = head(21), h3 = head(18), h4 = head(17), h5 = head(16), h6 = head(16))) } }
                else -> {
                    val lines = remember(body) { body.lines() }
                    SelectionContainer { LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(Edge, 6.dp, Edge, 72.dp)) {
                        items(lines) { Text(it, fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 19.sp) }
                        if (cut) item { Text("Дальше файл длиннее: откройте его в другом приложении", Modifier.padding(top = 16.dp), color = t.soft, fontSize = 14.sp) }
                    } }
                }
            }
        }
    }
}

private fun head(sp: Int) = TextStyle(fontSize = sp.sp, lineHeight = (sp * 1.28f).sp, fontWeight = FontWeight.SemiBold)

private fun decode(b: ByteArray): String = try {
    Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(b)).toString().removePrefix("\uFEFF")
} catch (e: java.nio.charset.CharacterCodingException) {
    val s = String(b, Charsets.UTF_8)
    // Обрезанный на середине буквы UTF-8 — всё ещё UTF-8; иначе это старая русская кодировка.
    if (s.count { it == '\uFFFD' } <= 3) s else String(b, Charset.forName("windows-1251"))
}

/** Страница живёт в пустом источнике: до других файлов ноутбука и телефона ей не дотянуться.
 *  Сам файл браузер читает потоком, поэтому и страница в сотню мегабайт не занимает память приложения. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun Page(addr: String) = AndroidView({ c ->
    WebView(c).apply {
        val home = "https://"+java.util.UUID.randomUUID()+".invalid/"
        settings.javaScriptEnabled = true; settings.domStorageEnabled = false
        settings.allowFileAccess = false; settings.allowContentAccess = false
        settings.useWideViewPort = true; settings.loadWithOverviewMode = true; settings.builtInZoomControls = true; settings.displayZoomControls = false
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = r.url.toString() != home
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                val none = WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), "".byteInputStream())
                if (r.url.toString() != home || !r.isForMainFrame) return none
                return try { WebResourceResponse("text/html", "utf-8", LocalFiles.file(addr).inputStream()) } catch (e: java.io.IOException) { none }
            }
        }
        loadUrl(home)
    }
}, Modifier.fillMaxSize(), onRelease = { it.destroy() })
