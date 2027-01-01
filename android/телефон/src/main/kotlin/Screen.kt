package work.maister.polka.local

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.zIndex
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.CachePolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

val Edge = 20.dp
/** Что открыто и на чём остановились: переживает замок. */
class Viewing(val items: List<Item>, var start: Int, var at: Long = 0)
/** Где на экране стоит миниатюра: из этого места раскрывается просмотр и туда же возвращается. */
class Places { val at = HashMap<String, LayoutCoordinates>(); var lifted by mutableStateOf<String?>(null) }
val LocalPlaces = staticCompositionLocalOf { Places() }

private data class Stage(val shelf: Shelf?, val depth: Int)

@Composable
fun localImageFile(addr:String,e:Entry): java.io.File? {
    val resolved by produceState<Pair<String,java.io.File?>?>(null,addr,e.mtime,e.size) {
        value=addr to withContext(Dispatchers.IO) { runCatching { LocalFiles.file(addr) }.getOrNull() }
    }
    return resolved?.takeIf{it.first==addr}?.second
}
@Composable
fun thumbRequest(addr: String, e: Entry): ImageRequest {
    val c = LocalContext.current
    val file=localImageFile(addr,e)
    return remember(addr,e.mtime,e.size,file) {
        ImageRequest.Builder(c).data(file).memoryCacheKey("local:$addr:${e.mtime}:${e.size}").build()
    }
}

@Composable
fun Screen(b: Browser, onVaultOpen: (() -> Unit)? = null) {
    val t = LocalTones.current
    val c = LocalContext.current
    var viewing by b::viewing
    var reading by b::reading
    var naming by remember { mutableStateOf<Item?>(null) }
    var making by remember { mutableStateOf(false) }
    var configuring by remember { mutableStateOf(false) }
    val places = remember { Places() }

    val life = LocalLifecycleOwner.current
    val here = b.here
    val category = b.category
    LaunchedEffect(here, category) { life.repeatOnLifecycle(Lifecycle.State.STARTED) { if (here != null) b.live(here) else { b.begin(); if (category != null) b.refreshCatalog() } } }

    fun open(i: Item, among: List<Item>, origin: Float) {
        fun show(kinds: Set<Int>) { val l = among.filter { it.e.kind in kinds }; viewing = Viewing(l, l.indexOfFirst { it.addr == i.addr }.coerceAtLeast(0)) }
        when (i.e.kind) {
            Kind.FOLDER -> if (b.query != null) b.jump(i.addr) else b.open(i.addr, i.e.name, origin)
            Kind.IMAGE, Kind.VIDEO -> show(setOf(Kind.IMAGE, Kind.VIDEO))
            Kind.AUDIO -> show(setOf(Kind.AUDIO))
            Kind.TEXT, Kind.WEB -> reading = i
            Kind.APP -> if(i.e.ext.equals("apk",true)) {
                val activity=c as? MainActivity
                if(activity!=null) activity.showInstaller(i.addr) else runCatching{openApk(c,i.addr)}.onFailure{b.tell("Установщик недоступен")}
            } else runCatching{openElsewhere(c,i.addr,i.e.name)}.onFailure{b.tell("Для пакетов APKS/XAPK нужен отдельный установщик")}
            else -> runCatching { openElsewhere(c, i.addr, i.e.name) }.onFailure { b.tell("Открыть нечем") }
        }
    }

    CompositionLocalProvider(LocalPlaces provides places) {
        Box(Modifier.fillMaxSize().background(t.ground)) {
            val now = Stage(here, b.path.size)
            val seek = remember { SeekableTransitionState(now) }
            LaunchedEffect(now) { if (seek.targetState != now || seek.currentState != now) seek.animateTo(now) }
            // Жест «назад» ведёт папку за пальцем: видно, куда вернётесь, ещё до того, как отпустили.
            PredictiveBackHandler(b.canUp && b.query == null && b.chosen.isEmpty() && viewing == null && reading == null) { moves ->
                val back = Stage(b.path.getOrNull(b.path.size - 2), b.path.size - 1)
                try { moves.collect { seek.seekTo(it.progress * .6f, back) }; b.up() } catch (e: CancellationException) { seek.animateTo(now); throw e }
            }
            rememberTransition(seek).AnimatedContent(
                contentKey = { it.shelf?.addr ?: "" },
                transitionSpec = {
                    val deeper = targetState.depth > initialState.depth
                    val o = TransformOrigin(.5f, (if (deeper) targetState.shelf else initialState.shelf)?.origin ?: .5f)
                    val move = spring<Float>(dampingRatio = .9f, stiffness = 520f)
                    if (deeper) (fadeIn(tween(160)) + scaleIn(move, .88f, o)) togetherWith (fadeOut(tween(110)) + scaleOut(move, 1.06f, o))
                    else (fadeIn(tween(170)) + scaleIn(move, 1.06f, o)) togetherWith (fadeOut(tween(130)) + scaleOut(move, .88f, o))
                },
            ) { p -> if (p.shelf != null) Folder(b, p.shelf, ::open, onVaultOpen) else Crossfade(if (b.here == null && b.hits != null) "search" else b.category?.name ?: "home", label = "home") { screen ->
                    when (screen) {
                        "search" -> Folder(b, b.everywhere, ::open, onVaultOpen)
                        "home" -> Home(b,onVaultOpen)
                        else -> CollectionScreen(b, Category.valueOf(screen), ::open, onVaultOpen)
                    }
                } }

            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .drawBehind { drawRect(Brush.verticalGradient(0f to Color.Transparent, .45f to t.ground.copy(.94f), 1f to t.ground)) }
                .padding(top = 22.dp).navigationBarsPadding().imePadding().padding(horizontal = 12.dp).padding(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Moving()
                NoteBar(b)
                Bottom(b, here, { making = true }, { naming = it }, { configuring = true })
                if (here == null && b.chosen.isEmpty() && b.query == null) HomeTabs(b)
            }

            Reader(reading) { reading = null }
            viewing?.let { v -> key(v) { Viewer(v, places, b) { viewing = null; places.lifted = null } } }
        }
    }
    BackHandler(b.category != null && b.query == null && b.chosen.isEmpty() && viewing == null && reading == null) { b.overview() }
    BackHandler((b.incoming.isNotEmpty() || b.carrying.isNotEmpty()) && !b.canUp) { b.incoming = emptyList(); b.carrying = emptyMap() }
    BackHandler(b.query != null) { b.closeSearch() }
    BackHandler(b.chosen.isNotEmpty()) { b.chosen.clear() }
    if(configuring) CategorySettings(b){configuring=false}
    if (making) NameDialog("Новая папка", "", "Создать", { making = false }) { b.mkdir(it) }
    naming?.let { i -> NameDialog("Новое имя", i.e.name, "Переименовать", { naming = null }) { b.rename(i.addr, i.e, it) } }
}

private fun look(role: Int): Pair<ImageVector, Int> = when (role) {
    1 -> Icons.home to Kind.FOLDER; 2 -> Icons.doc to Kind.DOCUMENT; 3 -> Icons.music to Kind.AUDIO; 4 -> Icons.picture to Kind.IMAGE
    5 -> Icons.film to Kind.PDF; 6 -> Icons.down to Kind.SHEET; 7 -> Icons.disk to Kind.OTHER; else -> Icons.folder to Kind.FOLDER
}

private data class DragSlot(val cat: Category, val x: Float, val y: Float, val w: Float, val h: Float)

/** A lifted item follows the actual pointer; the remaining keyed items spring into their new positions. */
private class CategoryDrag {
    var active by mutableStateOf<Category?>(null); private set
    var order by mutableStateOf<List<Category>?>(null); private set
    var x by mutableFloatStateOf(0f); private set
    var y by mutableFloatStateOf(0f); private set
    private var w = 0f
    private var h = 0f
    private var lastTarget: Category? = null
    fun start(slot: DragSlot, baseline: List<Category>) {
        active = slot.cat; order = baseline; x = slot.x; y = slot.y; w = slot.w; h = slot.h; lastTarget = null
    }
    fun move(delta: Offset, horizontal: Boolean) {
        if(active == null) return
        if(horizontal) x += delta.x
        y += delta.y
    }
    fun cross(slots: List<DragSlot>): Boolean {
        val a = active ?: return false
        val previous = order ?: return false
        val cx = x+w/2; val cy = y+h/2
        val target = slots.firstOrNull { cx >= it.x && cx < it.x+it.w && cy >= it.y && cy < it.y+it.h }?.cat ?: return false
        if(target == a) { lastTarget = null; return false }
        if(target == lastTarget) return false
        val from = previous.indexOf(a); val to = previous.indexOf(target)
        if(from<0 || to<0 || from==to) return false
        order = previous.toMutableList().apply { add(to,removeAt(from)) }
        lastTarget=target
        return true
    }
    fun edge(start: Int, end: Int): Float {
        if(active==null) return 0f
        val mid=y+h/2
        val band=h*1.1f
        return when { mid < start+band -> -((start+band-mid)/band).coerceIn(0f,1f)*h*.18f
            mid>end-band -> ((mid-end+band)/band).coerceIn(0f,1f)*h*.18f
            else -> 0f }
    }
    fun finish(): List<Category>? = order.also { cancel() }
    fun cancel() { active=null; order=null; lastTarget=null }
}

@Composable
private fun Modifier.lifted(drag: CategoryDrag, cat: Category, slot: DragSlot?): Modifier {
    val active = drag.active == cat
    val scale by animateFloatAsState(if(active) 1.045f else 1f, spring(.72f,500f), label="lift")
    // Snap while held; settle the residual offset with a spring on release.
    val dx by animateFloatAsState(if(active && slot!=null) drag.x-slot.x else 0f, if(active) snap() else spring(.8f,520f), label="dropX")
    val dy by animateFloatAsState(if(active && slot!=null) drag.y-slot.y else 0f, if(active) snap() else spring(.8f,520f), label="dropY")
    return zIndex(if(active) 10f else 0f).graphicsLayer { translationX=dx;translationY=dy;scaleX=scale;scaleY=scale;shadowElevation=if(active) 12.dp.toPx() else 0f;shape=RoundedCornerShape(16.dp);clip=false }
}

/** Начало: главные папки, закладки и диски в том же порядке, что в «Файлах» на ноутбуке. */
@Composable
private fun Home(b: Browser, onVaultOpen:(()->Unit)?) {
    val t = LocalTones.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    val drag = remember { CategoryDrag() }
    val gridState = rememberLazyGridState()
    val haptic = LocalHapticFeedback.current
    val enabled = (drag.order ?: b.categoryOrder).filterNot { it.name in b.hiddenCategories }
    fun slots() = gridState.layoutInfo.visibleItemsInfo.mapNotNull { item ->
        val key = item.key as? String ?: return@mapNotNull null
        if (!key.startsWith("c")) return@mapNotNull null
        val cat = Category.configurable.firstOrNull { "c"+it.name == key } ?: return@mapNotNull null
        DragSlot(cat,item.offset.x.toFloat(),item.offset.y.toFloat(),item.size.width.toFloat(),item.size.height.toFloat())
    }
    LaunchedEffect(drag.active) {
        while(drag.active!=null) {
            if(drag.cross(slots())) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
            val info=gridState.layoutInfo
            val step=drag.edge(info.viewportStartOffset,info.viewportEndOffset - info.afterContentPadding)
            if(step!=0f) gridState.scrollBy(step)
            delay(16)
        }
    }
    val main = b.home.filter { it.role != Role.BOOKMARK && it.role != Role.DISK }
    val marks = b.home.filter { it.role == Role.BOOKMARK }
    val disks = b.home.filter { it.role == Role.DISK }
    val tall = LocalWindowInfo.current.containerSize.height.toFloat()
    @Composable fun Modifier.opens(p: Place): Modifier {
        val y = remember { floatArrayOf(.5f) }
        return onPlaced { y[0] = ((it.positionInRoot().y + it.size.height / 2) / tall).coerceIn(0f, 1f) }
            .pointerInput(p.addr) { awaitEachGesture { awaitFirstDown(false); b.peek(p.addr) } }.clickable { b.open(p.addr, p.name, y[0]) }
    }
    PullRefreshPane(Modifier.fillMaxSize().statusBarsPadding(), enabled=drag.active==null && b.chosen.isEmpty() && b.query==null && b.incoming.isEmpty() && b.carrying.isEmpty(),
        atTop={ !gridState.canScrollBackward },refresh={ b.begin() },deepAction=onVaultOpen) {
    LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), gridState,
        contentPadding = PaddingValues(Edge, 14.dp, Edge, 210.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val whole: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
        item("head", whole) { Row(Modifier.padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Обзор", fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold)
                Text("Локальные файлы · без сети", Modifier.padding(top = 3.dp), color = t.soft, fontSize = 14.sp)
            }
        } }
        items(if (expanded) enabled else enabled.take(12), { "c" + it.name }) { cat ->
            val active = drag.active == cat
            val slot = if(active) slots().firstOrNull { it.cat == cat } else null
            val lift = Modifier.lifted(drag,cat,slot)
            Row(Modifier.then(if(active) Modifier else Modifier.animateItem(placementSpec = spring(.83f,460f))).then(lift)
                .padding(bottom = 9.dp).fillMaxWidth().height(72.dp)
                .clip(RoundedCornerShape(16.dp)).background(if(active) t.raised else t.card)
                .pointerInput(cat) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { slots().firstOrNull { it.cat==cat }?.let { drag.start(it,b.categoryOrder);haptic.performHapticFeedback(HapticFeedbackType.LongPress) } },
                        onDragEnd = { drag.finish()?.let { b.setCategories(it,b.hiddenCategories) } },
                        onDragCancel = { drag.cancel() },
                        onDrag = { change,delta -> change.consume();drag.move(delta,true);if(drag.cross(slots())) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) })
                }.clickable { b.collection(cat) }.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(categoryIcon(cat), null, Modifier.size(25.dp), tint = if (cat == Category.Favorites) t.accent else tint(cat.kind, t.dark))
                Text(cat.title, Modifier.weight(1f).padding(start = 10.dp), fontSize = 14.sp, lineHeight = 17.sp, maxLines = 3)
            }
        }
        if (enabled.size > 12) item("expand", whole) {
            Text(if (expanded) "Свернуть" else "Ещё ${enabled.size - 12}", Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { expanded = !expanded }.padding(12.dp), color = t.accent, fontSize = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
        if (enabled.isEmpty()) item("emptyCategories", whole) { Text("Типы скрыты. Измените их в настройках.", Modifier.padding(12.dp), color = t.soft) }
        item("folders", whole) { Text("Память устройства", Modifier.padding(top = 18.dp, bottom = 6.dp), color = t.soft, fontSize = 14.sp) }
        items(main, { "m" + it.addr }, { GridItemSpan(maxLineSpan) }) { p ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).opens(p).padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.folder, null, Modifier.size(26.dp), tint = t.accent)
                Text(p.addr.substringAfterLast('/'), Modifier.padding(start = 16.dp).weight(1f), fontSize = 16.sp)
                Icon(Icons.back, null, Modifier.size(18.dp).graphicsLayer { rotationZ = 180f }, tint = t.soft)
            }
        }
        @Composable fun Title(x: String) = Text(x, Modifier.padding(top = 18.dp, bottom = 6.dp), color = t.soft, fontSize = 14.sp)
        if (marks.isNotEmpty()) item("marks", whole) { Title("Закладки") }
        items(marks, { "b" + it.addr }, { GridItemSpan(maxLineSpan) }) { p ->
            Row(Modifier.animateItem().fillMaxWidth().clip(RoundedCornerShape(14.dp)).opens(p).padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.folder, null, Modifier.size(24.dp), tint = t.accent)
                Column(Modifier.padding(start = 16.dp)) {
                    Text(p.name, fontSize = 16.sp)
                    if (p.path.substringAfterLast('/') != p.name || p.path.count { it == '/' } > 1) Text(p.path, color = t.soft, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.StartEllipsis)
                }
            }
        }
        if (disks.isNotEmpty()) item("disks", whole) { Title("Диски") }
        items(disks, { "d" + it.addr }, { GridItemSpan(maxLineSpan) }) { p ->
            Row(Modifier.animateItem().fillMaxWidth().clip(RoundedCornerShape(14.dp)).opens(p).padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.disk, null, Modifier.size(24.dp), tint = t.soft)
                Column(Modifier.padding(start = 16.dp).weight(1f)) {
                    Row { Text(p.name, Modifier.weight(1f), fontSize = 16.sp); Text("свободно ${size(p.free)} из ${size(p.total)}", color = t.soft, fontSize = 13.sp) }
                    val used = if (p.total > 0) 1f - p.free.toFloat() / p.total else 0f
                    Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(t.raised).drawBehind { drawRect(if (used > .92f) t.bad else t.accent, size = Size(size.width * used, size.height)) })
                }
            }
        }
    }
    }
}

private fun categoryIcon(cat: Category): ImageVector = when(cat) {
    Category.Documents -> Icons.doc; Category.Images -> Icons.picture; Category.Video -> Icons.film
    Category.Music -> Icons.music; Category.Archives -> Icons.archive; Category.Apps -> Icons.app
    Category.Downloads -> Icons.down; Category.Favorites -> Icons.star; Category.Screens -> Icons.scan
    Category.Camera -> Icons.camera; Category.Recorder -> Icons.mic; Category.Telegram -> Icons.send
    Category.Html -> Icons.outside; Category.Code -> Icons.code; Category.Books -> Icons.book; Category.Tables -> Icons.table
    Category.Models -> Icons.cube; Category.Fonts -> Icons.font; Category.Recent -> Icons.clock
}

@Composable
private fun CategorySettings(b: Browser, dismiss: () -> Unit) {
    val t = LocalTones.current
    val haptic = LocalHapticFeedback.current
    var startRecent by remember { mutableStateOf(b.startRecent) }
    var order by remember { mutableStateOf(b.categoryOrder) }
    var hidden by remember { mutableStateOf(b.hiddenCategories) }
    val drag = remember { CategoryDrag() }
    val list = rememberLazyListState()
    val visible = drag.order ?: order
    fun slots() = list.layoutInfo.visibleItemsInfo.mapNotNull { item ->
        val cat=Category.configurable.firstOrNull { it.name==item.key } ?: return@mapNotNull null
        DragSlot(cat,0f,item.offset.toFloat(),10000f,item.size.toFloat())
    }
    fun pick(cat:Category) { slots().firstOrNull { it.cat==cat }?.let { drag.start(it,order);haptic.performHapticFeedback(HapticFeedbackType.LongPress) } }
    fun move(delta:Offset) { drag.move(delta,false);if(drag.cross(slots())) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    fun finish() { drag.finish()?.let { order=it } }
    fun shift(cat:Category,step:Int):Boolean { val i=order.indexOf(cat);val to=i+step;if(i<0||to !in order.indices)return false;order=order.toMutableList().apply{add(to,removeAt(i))};return true }
    LaunchedEffect(drag.active) {
        while(drag.active!=null) {
            if(drag.cross(slots())) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
            val info=list.layoutInfo
            val step=drag.edge(info.viewportStartOffset,info.viewportEndOffset)
            if(step!=0f) list.scrollBy(step)
            delay(16)
        }
    }
    AlertDialog(onDismissRequest = dismiss, containerColor = t.card,
        title = { Text("Настройки", fontSize = 23.sp) },
        text = {
            Column(Modifier.heightIn(max = 520.dp)) {
                Text("Стартовый экран",fontSize=15.sp,fontWeight=FontWeight.SemiBold)
                Row(Modifier.padding(top=6.dp,bottom=14.dp).fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(t.ground).padding(3.dp).selectableGroup(),
                    horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                    listOf(false to "Обзор",true to "Недавние").forEach{(recent,title)->
                        val selected=startRecent==recent
                        Box(Modifier.weight(1f).height(41.dp).clip(RoundedCornerShape(10.dp)).background(if(selected)t.accent.copy(.18f) else Color.Transparent)
                            .selectable(selected=selected,role=androidx.compose.ui.semantics.Role.RadioButton,onClick={startRecent=recent}),Alignment.Center){
                            Text(title,color=if(selected)t.accent else t.soft,fontSize=14.sp,fontWeight=if(selected)FontWeight.SemiBold else FontWeight.Medium)
                        }
                    }
                }
                Text("Типы файлов",fontSize=15.sp,fontWeight=FontWeight.SemiBold)
                Text("Удержите тип или потяните за ручку", color = t.soft, fontSize = 13.sp)
                LazyColumn(Modifier.weight(1f, fill = false), state=list, verticalArrangement=Arrangement.spacedBy(3.dp)) {
                    items(visible,key={it.name}) { cat ->
                        val active=drag.active==cat
                        val lift=Modifier.lifted(drag,cat,if(active)slots().firstOrNull{it.cat==cat}else null)
                        Row(Modifier.then(if(active)Modifier else Modifier.animateItem(placementSpec=spring(.83f,460f))).then(lift)
                            .fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if(active)t.raised else t.card)
                            .heightIn(min=52.dp).semantics { customActions=listOf(CustomAccessibilityAction("Выше") { shift(cat,-1) },CustomAccessibilityAction("Ниже") { shift(cat,1) }) },
                            verticalAlignment=Alignment.CenterVertically) {
                            Checkbox(cat.name !in hidden, { on -> hidden = if (on) hidden - cat.name else hidden + cat.name })
                            Text(cat.title, Modifier.weight(1f).pointerInput(cat) {
                                detectDragGesturesAfterLongPress(onDragStart={pick(cat)},onDragEnd={finish()},onDragCancel={drag.cancel()},onDrag={change,delta->change.consume();move(delta)})
                            }, fontSize=14.sp,lineHeight=17.sp)
                            Box(Modifier.size(48.dp).semantics { contentDescription="Переместить: ${cat.title}" }
                                .pointerInput(cat) { detectDragGestures(onDragStart={pick(cat)},onDragEnd={finish()},onDragCancel={drag.cancel()},onDrag={change,delta->change.consume();move(delta)}) }, Alignment.Center) {
                                Icon(Icons.grip,null,Modifier.size(22.dp),tint=if(active)t.accent else t.soft)
                            }
                        }
                    }
                }
                TextButton(onClick = { drag.cancel();order = Category.configurable; hidden = emptySet() }) { Text("Сбросить типы") }
            }
        },
        confirmButton = { TextButton(onClick = { b.setCategories(drag.order ?: order,hidden); b.setStartScreen(startRecent); dismiss() }) { Text("Готово") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Отмена") } })
}

@Composable
private fun HomeTabs(b: Browser) {
    val t = LocalTones.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(t.card).padding(3.dp)) {
        listOf(false, true).forEach { recent ->
            val active = b.recentTab == recent
            val ink = if (active) t.accent else t.soft
            Column(Modifier.weight(1f).clip(RoundedCornerShape(19.dp)).then(if (active) Modifier.background(t.raised) else Modifier)
                .clickable { if (recent) b.collection(Category.Recent) else b.overview() }.padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(if (recent) Icons.clock else Icons.folder, null, Modifier.size(22.dp), tint = ink)
                Text(if (recent) "Недавние" else "Обзор", color = ink, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun CollectionScreen(b: Browser, cat: Category, open: (Item, List<Item>, Float) -> Unit, onVaultOpen:(()->Unit)?) {
    val t = LocalTones.current
    val catalog = if(cat == Category.Recent) b.quickRecent ?: b.catalog else b.catalog; val q = b.query; val favorites = b.favorites; val sort = b.sort
    val recent = cat == Category.Recent
    val rendered by produceState<Pair<Catalog?,ListPresentation?>?>(null,catalog,q,cat,favorites,sort) {
        val prepared=withContext(Dispatchers.Default) {
            val ctx=currentCoroutineContext()
            val check={ctx.ensureActive()}
            val entries=collectionSelection(cat,catalog,q,favorites,sort,check)
            presentEntries(entries,null,true,recent&&sort==Sort.Time,sort,check)
        }
        value=catalog to prepared
    }
    val prepared=rendered?.second
    // The old projection can remain on screen while a new one is prepared,
    // but it must not look like the final reconciled inventory.
    val updating=b.catalogUpdating || (catalog!=null && rendered?.first!==catalog)
    val all=prepared?.all.orEmpty()
    val count=prepared?.all?.size
    val grid=b.collectionTiles(cat)
    val collectionScroll=rememberLazyGridState()
    var previousSort by rememberSaveable(cat){mutableStateOf(sort.name)}
    LaunchedEffect(sort){if(previousSort!=sort.name){collectionScroll.scrollToItem(0);previousSort=sort.name}}
    val dayGroups=prepared?.dayGroups ?: (recent&&sort==Sort.Time)
    val groups=prepared?.groups.orEmpty()
    var folded by rememberSaveable(cat) { mutableStateOf(arrayListOf<String>()) }
    val haptic = LocalHapticFeedback.current
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Column(Modifier.padding(horizontal=Edge).padding(top=14.dp,bottom=12.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                if(!recent) Box(Modifier.padding(end=7.dp).size(36.dp).clip(CircleShape).clickable{b.overview()},Alignment.Center){Icon(Icons.back,"К обзору",Modifier.size(23.dp),tint=t.soft)}
                Text(cat.title,Modifier.weight(1f),fontSize=30.sp,lineHeight=36.sp,fontWeight=FontWeight.SemiBold)
            }
            Text(when { count == null -> b.catalogError ?: "Собираю файлы…"
                count == 0 -> if (updating) "Уточняю состав…" else if (b.catalogError!=null) "Не удалось уточнить состав" else if (cat == Category.Favorites) "Удержите файл и нажмите звезду" else "Пока здесь пусто"
                else -> plural(count,"файл","файла","файлов")+if(recent&&count==500)" · последние 500" else ""
            }+when {
                updating && count!=null && count>0 -> " · уточняю"
                b.catalogError!=null && count!=null && count>0 -> " · не удалось уточнить"
                catalog?.limited==true -> " · неполный индекс"
                else -> ""
            },color=t.soft,fontSize=14.sp)
            SortSwitch(b,Modifier.padding(top=12.dp))
        }
        PullRefreshPane(Modifier.fillMaxSize(), enabled=b.chosen.isEmpty() && b.query==null && b.incoming.isEmpty() && b.carrying.isEmpty(),
            atTop={ !collectionScroll.canScrollBackward },refresh={ b.refreshCatalogAndWait() },deepAction=onVaultOpen) {
        LazyVerticalGrid(if (grid) GridCells.Fixed(if (recent) 4 else 3) else GridCells.Fixed(1),
            Modifier.fillMaxSize(),state=collectionScroll,contentPadding = PaddingValues(start = if (grid) 14.dp else 0.dp, end = if (grid) 14.dp else 0.dp, bottom = 194.dp),
            horizontalArrangement = Arrangement.spacedBy(if (grid) 8.dp else 0.dp)) {
            groups.forEach { (label, members) ->
                if (label.isNotEmpty() && members.isNotEmpty()) item("group:$label", { GridItemSpan(maxLineSpan) }) {
                    GroupHeading(label,members.size,if(grid)6.dp else Edge,dayGroups && label in folded,
                        if(dayGroups){{folded=ArrayList(folded).apply{if(!remove(label))add(label)}}}else null)
                }
                if (!dayGroups || label !in folded) items(members, { it.addr }) { i ->
                    val picked = i.addr in b.chosen
                    val touch = Modifier.clip(RoundedCornerShape(12.dp)).background(if (picked) t.accent.copy(.15f) else Color.Transparent)
                        .combinedClickable(onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); b.toggle(i.addr, i.e) }) {
                            if (b.chosen.isNotEmpty()) b.toggle(i.addr, i.e) else open(i, all, .5f)
                        }
                    if (grid) {
                        Column(touch.padding(bottom = 10.dp)) {
                            Box { Badge(i.e,i.addr,0,Modifier.fillMaxWidth().aspectRatio(1f)); Tick(picked,Modifier.align(Alignment.BottomEnd).padding(4.dp)) }
                            Text(i.e.name, Modifier.padding(top = 5.dp), fontSize = 12.sp, lineHeight = 14.sp,maxLines = 2,overflow = TextOverflow.MiddleEllipsis)
                            Text(size(i.e.size), color=t.soft,fontSize=11.sp,maxLines=1)
                            Text(i.e.parent.substringAfterLast('/'), color=t.soft,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                    } else Line(i,picked,true,b,touch)
                }
            }
        }
        }
    }
}

@Composable
private fun Folder(b: Browser, s: Shelf, open: (Item, List<Item>, Float) -> Unit, onVaultOpen:(()->Unit)?) {
    val t = LocalTones.current
    val found = if ((b.here === s || s === b.everywhere) && b.query != null) b.hits else null
    val hidden = b.hidden
    val source=found ?: s.entries
    val folderAddress=if(found!=null)null else s.addr
    val sort=b.sort
    val prepared by produceState<ListPresentation?>(null,ListIdentity(source),folderAddress,hidden,sort) {
        value=withContext(Dispatchers.Default) {
            val ctx=currentCoroutineContext()
            presentEntries(source,folderAddress,found!=null||hidden,false,sort) { ctx.ensureActive() }
        }
    }
    // A delayed search/folder result can never masquerade as the other view.
    // Null source means loading or an error, not a stale previous folder.
    val shown=prepared?.takeIf { source!=null && it.folderAddress==folderAddress }
    val items=shown?.all
    val groups=shown?.groups.orEmpty()
    val tiles = found == null && b.tiles(s)
    val haptic = LocalHapticFeedback.current
    val tall = LocalWindowInfo.current.containerSize.height.toFloat()
    val state = if (found != null) rememberLazyGridState() else s.scroll
    var lastSort by remember(s){mutableStateOf(b.sort)}
    LaunchedEffect(b.sort){if(lastSort!=b.sort){state.scrollToItem(0);lastSort=b.sort}}

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Trail(b, s)
        Head(s,items?.size,shown?.folders?:0,found!=null,Edge)
        SortSwitch(b,Modifier.padding(horizontal=Edge).padding(bottom=8.dp))
        PullRefreshPane(Modifier.fillMaxSize(), enabled=found==null && b.here===s && b.query==null && b.chosen.isEmpty() && b.incoming.isEmpty() && b.carrying.isEmpty(),
            atTop={ !state.canScrollBackward },refresh={ b.refreshFolder(s).join() },deepAction=onVaultOpen) {
        LazyVerticalGrid(if (tiles) GridCells.Fixed(3) else GridCells.Fixed(1), Modifier.fillMaxSize(), state,
            contentPadding = PaddingValues(start = if (tiles) Edge else 0.dp, end = if (tiles) Edge else 0.dp, bottom = 132.dp),
            horizontalArrangement = Arrangement.spacedBy(if (tiles) 8.dp else 0.dp)) {
            groups.forEach { (label,members) ->
                if(label.isNotEmpty()&&members.isNotEmpty()) item("group:$label",{GridItemSpan(maxLineSpan)}){
                    GroupHeading(label,members.size,if(tiles)0.dp else Edge)
                }
                items(members,{it.addr},contentType={if(tiles)1 else 0}) { i ->
                val picked = i.addr in b.chosen
                val glow by animateFloatAsState(if (picked) 1f else if (found == null && i.e.name in s.fresh) .8f else 0f, tween(420), label = "glow")
                val spot = remember { floatArrayOf(.5f) }
                val touch = Modifier.animateItem(fadeInSpec = null, placementSpec = spring(.85f, 420f), fadeOutSpec = null)
                    .onPlaced { spot[0] = ((it.positionInRoot().y + it.size.height / 2) / tall).coerceIn(0f, 1f) }
                    .then(if (tiles) Modifier.clip(RoundedCornerShape(14.dp)) else Modifier)
                    .drawBehind { if (glow > 0) drawRect(t.accent.copy(.16f * glow)) }
                    .then(if (i.e.isFolder) Modifier.pointerInput(i.addr) { awaitEachGesture { awaitFirstDown(false); b.peek(i.addr) } } else Modifier)
                    .combinedClickable(onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); b.toggle(i.addr, i.e) }) {
                        if (b.chosen.isNotEmpty()) { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); b.toggle(i.addr, i.e) } else open(i, items.orEmpty(), spot[0])
                    }
                if (tiles) Tile(i, picked, touch) else Line(i, picked, found != null, b, touch)
                }
            }
        }
        }
    }
}

@Composable
private fun SortSwitch(b:Browser,modifier:Modifier=Modifier) {
    val t=LocalTones.current
    val haptic=LocalHapticFeedback.current
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(t.card).padding(3.dp).selectableGroup(),
        horizontalArrangement=Arrangement.spacedBy(3.dp)) {
        listOf(Sort.Time to "Свежие",Sort.Type to "Тип · А–Я",Sort.Name to "А–Я").forEach { (mode,title) ->
            val selected=b.sort==mode
            val bg by animateColorAsState(if(selected)t.accent.copy(.17f)else Color.Transparent,tween(150),label="sort")
            val ink by animateColorAsState(if(selected)t.accent else t.soft,tween(150),label="sortInk")
            Box(Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(12.dp)).background(bg)
                .selectable(selected=selected,role=androidx.compose.ui.semantics.Role.Tab,onClick={
                    if(!selected){haptic.performHapticFeedback(HapticFeedbackType.SegmentTick);b.arrange(mode)}
                }),Alignment.Center) {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    if(mode==Sort.Time)Icon(Icons.clock,null,Modifier.size(16.dp),tint=ink)
                    else if(mode==Sort.Type)Icon(Icons.grid,null,Modifier.size(15.dp),tint=ink)
                    Text(title,color=ink,fontSize=13.sp,fontWeight=if(selected)FontWeight.SemiBold else FontWeight.Medium,maxLines=1)
                }
            }
        }
    }
}

@Composable
private fun GroupHeading(label:String,count:Int,edge:androidx.compose.ui.unit.Dp,collapsed:Boolean=false,toggle:(()->Unit)?=null){
    val t=LocalTones.current
    Row(Modifier.fillMaxWidth().then(if(toggle!=null)Modifier.clickable(onClick=toggle)else Modifier)
        .padding(horizontal=edge,vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(label,color=t.soft,fontSize=13.sp,fontWeight=FontWeight.SemiBold)
        Text("  ·  $count",color=t.soft,fontSize=12.sp)
        Spacer(Modifier.weight(1f))
        if(toggle!=null)Icon(Icons.back,null,Modifier.size(17.dp).graphicsLayer{rotationZ=if(collapsed)-90f else 90f},tint=t.soft)
    }
}

/** Путь сверху: любое слово в нём — дорога назад. */
@Composable
private fun Trail(b: Browser, s: Shelf) {
    val t = LocalTones.current
    val scroll = rememberScrollState()
    LaunchedEffect(scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(Modifier.fillMaxWidth().height(48.dp).horizontalScroll(scroll).padding(horizontal = Edge - 6.dp), verticalAlignment = Alignment.CenterVertically) {
        val above = b.path.takeWhile { it !== s }
        @Composable fun step(text: String, act: () -> Unit) = Text(text, Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = act).padding(6.dp, 8.dp), color = t.soft, fontSize = 14.sp, maxLines = 1)
        run {
            Box(Modifier.padding(horizontal = 6.dp).size(7.dp).background(Color(0xFF6CC08B), CircleShape).semantics { contentDescription = "Локальное хранилище" })
            step(b.host) { b.closeSearch(); b.path.clear() }
            above.forEach { p -> Text("/", color = t.soft.copy(.5f), fontSize = 14.sp); step(p.name) { b.upTo(p) } }
        }
    }
}

@Composable
private fun Head(s: Shelf, count: Int?, directories: Int, found: Boolean, edge: androidx.compose.ui.unit.Dp) {
    val t = LocalTones.current
    Column(Modifier.padding(horizontal = edge).padding(top = 2.dp, bottom = 14.dp)) {
        Text(if (found) "Найдено" else s.name, fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis)
        val text = when {
            s.error != null && count == null -> s.error!!
            count == null -> "Открываю"
            count == 0 -> if (found) "Ничего с таким именем" else "Здесь пусто"
            else -> {
                val d = directories; val f = count - d
                listOfNotNull(if (d > 0) plural(d, "папка", "папки", "папок") else null, if (f > 0) plural(f, "файл", "файла", "файлов") else null,
                    if (!found && s.free > 0) "свободно ${size(s.free)}" else null).joinToString(" · ")
            }
        }
        Text(text, Modifier.padding(top = 3.dp), color = t.soft, fontSize = 14.sp)
    }
}

@Composable
private fun Line(i: Item, picked: Boolean, found: Boolean, b: Browser, touch: Modifier) {
    val t = LocalTones.current
    Row(touch.fillMaxWidth().padding(horizontal = Edge, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Box { Badge(i.e, i.addr, 48); Tick(picked, Modifier.align(Alignment.BottomEnd).offset(5.dp, 5.dp)) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(i.e.name, fontSize = 16.sp, lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.MiddleEllipsis)
            val meta = if (found) i.e.parent.substringAfter('/', "Система").replace("/", " / ")
                else if (i.e.isFolder) (if (i.e.count < 0) "" else if (i.e.count == 0) "пусто · " else plural(i.e.count, "вещь", "вещи", "вещей") + " · ") + moment(i.e.mtime)
                else size(i.e.size) + " · " + moment(i.e.mtime)
            Text(meta, Modifier.padding(top = 2.dp), color = t.soft, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.StartEllipsis)
        }
    }
}

@Composable
private fun Tile(i: Item, picked: Boolean, touch: Modifier) {
    val t = LocalTones.current
    Column(touch.padding(bottom = 10.dp)) {
        Box { Badge(i.e, i.addr, 0, Modifier.fillMaxWidth().aspectRatio(1f)); Tick(picked, Modifier.align(Alignment.BottomEnd).padding(6.dp)) }
        Text(remember(i.e.name) { i.e.name.breakable() }, Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp, bottom = 4.dp), fontSize = 12.sp, lineHeight = 15.sp, color = t.ink.copy(.82f))
    }
}

@Composable
private fun Tick(on: Boolean, m: Modifier) {
    val t = LocalTones.current
    AnimatedVisibility(on, m, scaleIn(spring(.55f, 600f)) + fadeIn(), scaleOut() + fadeOut()) {
        Box(Modifier.size(22.dp).background(t.accent, CircleShape), Alignment.Center) { Icon(Icons.check, "Выбрано", Modifier.size(15.dp), tint = t.onAccent) }
    }
}

/** Лицо файла: снимок, кадр или обложка, а если их нет — расширение в цвете рода. */
@Composable
fun Badge(e: Entry, addr: String, dp: Int, m: Modifier = Modifier.size(dp.dp)) {
    val t = LocalTones.current
    val c = tint(e.kind, t.dark)
    val places = LocalPlaces.current
    val placed=remember(addr) { arrayOfNulls<LayoutCoordinates>(1) }
    DisposableEffect(addr,places) { onDispose { if(places.at[addr]===placed[0])places.at.remove(addr) } }
    Box(m.onPlaced { placed[0]=it;places.at[addr] = it }.graphicsLayer { alpha = if (places.lifted == addr) 0f else 1f }
        .clip(RoundedCornerShape(12.dp)).background(if (e.isFolder) t.card else c.copy(if (t.dark) .13f else .11f)), Alignment.Center) {
        if (e.isFolder) Icon(Icons.folder, null, Modifier.fillMaxSize(.5f), tint = t.accent)
        else if (ArtifactPresentation.candidate(e)) ArtifactBadge(addr,e,dp)
        else {
            var seen by remember(addr, e.mtime) { mutableStateOf(false) }
            if (!seen) Text(e.ext.take(4).uppercase().ifEmpty { "·" }, color = c, fontSize = if (dp == 0) 17.sp else if (e.ext.length > 3) 11.sp else 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            if (e.pictured) {
                LocalThumbnail(addr,e,Modifier.fillMaxSize(if(e.kind==Kind.APP).76f else 1f)) { seen = true }
                if (e.kind == Kind.VIDEO && seen) Icon(Icons.play, null, Modifier.size(if (dp == 0) 26.dp else 18.dp), tint = Color.White)
            }
        }
    }
}

private enum class Mode { Plain, Search, Chosen, Carry }

@Composable
private fun Bottom(b: Browser, s: Shelf?, make: () -> Unit, name: (Item) -> Unit, settings: () -> Unit) {
    val t = LocalTones.current
    val c = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { l: List<Uri> -> if (l.isNotEmpty() && s != null) Transfers.upload(c, l, s.addr) }
    val mode = when { b.chosen.isNotEmpty() -> Mode.Chosen; b.incoming.isNotEmpty() || b.carrying.isNotEmpty() -> Mode.Carry; b.query != null -> Mode.Search; else -> Mode.Plain }
    Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
    AnimatedContent(mode, Modifier.clip(RoundedCornerShape(26.dp)).background(t.raised), label = "bottom",contentAlignment=Alignment.Center,
        transitionSpec = { (fadeIn(tween(145)) + scaleIn(tween(145),initialScale=.97f)) togetherWith fadeOut(tween(95)) using SizeTransform(clip=false){_,_->spring(.86f,460f)} }) { m ->
        when (m) {
            Mode.Plain -> Row(Modifier.height(52.dp).padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                val cat=b.category
                Press(Icons.search,if(s==null&&cat==null)"Найти на телефоне" else "Найти здесь",t.accent){b.startSearch()}
                if(cat!=null) {
                    Press(Icons.refresh,"Обновить"){b.refreshCatalog(true)}
                    val grid=b.collectionTiles(cat)
                    Press(if(grid)Icons.rows else Icons.grid,if(grid)"Списком" else "Плиткой"){b.toggleCollectionTiles(cat)}
                }
                if(s==null) Press(Icons.settings,"Настройки"){settings()}
                if (s != null) {
                    Press(Icons.refresh,"Обновить"){b.refreshFolder(s)}
                    val tiles=b.tiles(s)
                    Press(if(tiles)Icons.rows else Icons.grid,if(tiles)"Списком" else "Плиткой"){b.toggleTiles(s)}
                    Box {
                        var on by remember { mutableStateOf(false) }
                        Press(Icons.sort, "Порядок и скрытые файлы") { on = true }
                        DropdownMenu(on, { on = false }, shape = RoundedCornerShape(18.dp)) {
                            Sort.entries.forEach { o -> DropdownMenuItem({ Text(o.label, fontSize = 16.sp) }, { b.arrange(o); on = false }, trailingIcon = { if (b.sort == o) Icon(Icons.check, null, Modifier.size(20.dp), tint = t.accent) }) }
                            HorizontalDivider(color = t.soft.copy(.2f))
                            DropdownMenuItem({ Text("Скрытые файлы", fontSize = 16.sp) }, { b.toggleHidden(); on = false }, trailingIcon = { if (b.hidden) Icon(Icons.check, null, Modifier.size(20.dp), tint = t.accent) })
                        }
                    }
                    Box {
                        var on by remember { mutableStateOf(false) }
                        Box(Modifier.padding(horizontal=2.dp).size(43.dp).clip(CircleShape).background(t.accent).clickable { on = true }, Alignment.Center) { Icon(Icons.plus, "Добавить", Modifier.size(24.dp), tint = t.onAccent) }
                        DropdownMenu(on, { on = false }, shape = RoundedCornerShape(18.dp)) {
                            DropdownMenuItem({ Text("Импортировать файл", fontSize = 16.sp) }, { on = false; pick.launch(arrayOf("*/*")) }, leadingIcon = { Icon(Icons.up, null, Modifier.size(22.dp)) })
                            DropdownMenuItem({ Text("Новая папка", fontSize = 16.sp) }, { on = false; make() }, leadingIcon = { Icon(Icons.newFolder, null, Modifier.size(22.dp)) })
                        }
                    }
                }
            }
            Mode.Search -> Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 18.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.requestFocus() }
                Icon(Icons.search, null, Modifier.size(22.dp), tint = t.accent); Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f)) {
                    if (b.query.isNullOrEmpty()) Text("Имя или его часть", color = t.soft, fontSize = 16.sp)
                    BasicTextField(b.query ?: "", b::search, Modifier.fillMaxWidth().focusRequester(focus), textStyle = TextStyle(t.ink, 16.sp), singleLine = true, cursorBrush = SolidColor(t.accent))
                }
                Press(Icons.close, "Закрыть поиск") { b.closeSearch() }
            }
            Mode.Carry -> Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                val n = b.incoming.size + b.carrying.size
                val fresh = b.incoming.isNotEmpty()
                Text(if (s == null) "Откройте нужную папку" else plural(n, "вещь", "вещи", "вещей"), Modifier.weight(1f), fontSize = 16.sp, maxLines = 1)
                Press(Icons.close, "Отменить") { b.incoming = emptyList(); b.carrying = emptyMap() }
                if (s != null) {
                    if (!fresh) Text("Копию", Modifier.clip(CircleShape).clickable { b.dropHere(true) }.padding(14.dp, 11.dp), color = t.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (fresh) "Положить сюда" else "Сюда", Modifier.clip(CircleShape).background(t.accent).clickable { b.dropHere() }.padding(16.dp, 11.dp), color = t.onAccent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Mode.Chosen -> Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp)) {
                val held = b.chosen.toMap()
                val files = held.map { it.key to it.value }
                Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    val sum = held.values.sumOf { it.size }
                    Text("Выбрано: ${held.size}" + if (sum > 0) " · ${size(sum)}" else "", Modifier.weight(1f), fontSize = 15.sp, color = t.soft)
                    Press(Icons.all, "Выбрать всё") { (b.hits?.map { Item("${it.parent}/${it.name}", it) } ?: b.category?.let { cat -> b.collectionEntries(cat)?.map { Item("${it.parent}/${it.name}", it) } } ?: s?.entries.orEmpty().filter { b.hidden || !it.hidden }.map { Item("${s!!.addr}/${it.name}", it) }).forEach { b.chosen[it.addr] = it.e } }
                    Press(Icons.close, "Снять выбор") { b.chosen.clear() }
                }
                Row(Modifier.fillMaxWidth()) {
                    if (held.values.none { it.isFolder }) Deed(Icons.share, "Поделиться") { shareOut(c, files); b.chosen.clear() }
                    if (held.values.none { it.isFolder }) Deed(Icons.star, if (held.keys.all { it in b.favorites }) "Убрать ★" else "В избранное") { b.favoriteSelected() }
                    Deed(Icons.move, "Перенести") { b.carry() }
                    if (held.size == 1) Deed(Icons.pencil, "Имя") { name(Item(files[0].first, files[0].second)) }
                    Deed(Icons.trash, "В корзину", t.bad) { b.trash(held) }
                }
            }
        }
    }
    }
}

@Composable
fun Press(icon: ImageVector, what: String, tint: Color = LocalTones.current.ink, act: () -> Unit) =
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = act), Alignment.Center) { Icon(icon, what, Modifier.size(23.dp), tint = tint) }

@Composable
private fun RowScope.Deed(icon: ImageVector, what: String, tint: Color = LocalTones.current.ink, act: () -> Unit) =
    Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable(onClick = act).padding(vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(24.dp), tint = tint); Text(what, Modifier.padding(top = 4.dp), color = tint, fontSize = 12.sp, maxLines = 1)
    }

@Composable
private fun NoteBar(b: Browser) {
    val t = LocalTones.current
    val n = b.note
    LaunchedEffect(n) { if (n != null) { delay(if (n.act != null) 7000 else 3500); if (b.note === n) b.note = null } }
    AnimatedContent(n, label = "note", transitionSpec = { (slideInVertically(spring(.8f, 500f)) { it } + fadeIn()) togetherWith fadeOut(tween(120)) }) { x ->
        if (x != null) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(t.ink).padding(start = 18.dp, end = 6.dp).heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(x.text, Modifier.weight(1f).padding(vertical = 8.dp), color = t.ground, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.MiddleEllipsis)
            if (x.action != null) Text(x.action, Modifier.clip(CircleShape).clickable { x.act?.invoke(); b.note = null }.padding(14.dp, 12.dp), color = if (t.dark) Color(0xFF8F5600) else Color(0xFFF0B45B), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Идущие передачи: сколько, как быстро, и крестик, который действительно останавливает. */
@Composable
private fun Moving() {
    val t = LocalTones.current
    val l by Transfers.list.collectAsStateWithLifecycle()
    l.takeLast(3).forEach { x -> key(x.id) {
        val part by animateFloatAsState(if (x.finished && x.error == null) 1f else if (x.total > 0) (x.done.toFloat() / x.total).coerceIn(0f, 1f) else 0f, tween(260, easing = LinearEasing), label = "part")
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(t.raised)
            .drawBehind { drawRect((if (x.error != null) t.bad else t.accent).copy(.22f), Offset.Zero, Size(size.width * part, size.height)) }
            .padding(start = 18.dp).heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (x.finished && x.error == null) Icons.check else when (x.way) { Way.Down -> Icons.down; Way.Up -> Icons.up; else -> Icons.move }, null, Modifier.size(20.dp), tint = if (x.error != null) t.bad else t.accent)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(x.title, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                Text(x.error ?: if (x.finished) ("Готово") else if (x.total == 0L) "Готовлю список" else "${size(x.done)} из ${size(x.total)}" + if (x.way == Way.Within) "" else " · ${size(x.speed)}/с", color = if (x.error != null) t.bad else t.soft, fontSize = 13.sp, maxLines = 1)
            }
            if (x.way == Way.Within) Spacer(Modifier.width(18.dp)) else Press(Icons.close, if (x.finished) "Скрыть" else "Остановить", t.soft) { if (x.finished) Transfers.dismiss(x.id) else Transfers.cancel(x.id) }
        }
    } }
}

@Composable
private fun NameDialog(title: String, was: String, ok: String, close: () -> Unit, done: (String) -> Unit) {
    val t = LocalTones.current
    // Выделено только имя без расширения: чаще всего меняют именно его.
    val stem = was.lastIndexOf('.').takeIf { it > 0 } ?: was.length
    var v by remember { mutableStateOf(TextFieldValue(was, TextRange(0, stem))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(60); focus.requestFocus() }
    val good = v.text.isNotBlank() && v.text != was && !v.text.contains('/') && !v.text.trim().startsWith(".")
    fun go() { if (good) { close(); done(v.text) } }
    AlertDialog(close, { TextButton(::go, enabled = good) { Text(ok, fontSize = 16.sp) } }, dismissButton = { TextButton(close) { Text("Отмена", color = t.soft, fontSize = 16.sp) } },
        title = { Text(title, fontSize = 21.sp) }, containerColor = t.raised,
        text = { OutlinedTextField(v, { v = it }, Modifier.fillMaxWidth().focusRequester(focus), shape = RoundedCornerShape(14.dp), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { go() }) })
}
