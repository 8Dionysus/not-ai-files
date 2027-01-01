package work.maister.polka.local

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Папка на экране. Живёт, пока открыта выше или ниже по пути, и помнит, где вы остановились. */
class Shelf(val addr: String, val name: String) {
    var entries by mutableStateOf<List<Entry>?>(null)
    var free by mutableStateOf(0L)
    var error by mutableStateOf<String?>(null)
    var refreshing by mutableStateOf(false)
    var autoTiles by mutableStateOf(false)
    /** Что появилось, пока папка была на экране: такие строки на миг подсвечиваются. */
    val fresh = mutableStateMapOf<String, Unit>()
    val scroll = LazyGridState()
    /** Высота, на которой палец открыл папку: оттуда она и раскрывается. */
    var origin = .5f
}

class Note(val text: String, val action: String? = null, val act: (() -> Unit)? = null)

class Browser(app: Application) : AndroidViewModel(app) {
    var viewing by mutableStateOf<Viewing?>(null)
    var reading by mutableStateOf<Item?>(null)
    private val prefs = app.getSharedPreferences("view", Context.MODE_PRIVATE)
    var categoryOrder by mutableStateOf(run {
        val saved = prefs.getString("categoryOrder", "").orEmpty().split(',').mapNotNull { n -> Category.configurable.firstOrNull { it.name == n } }.distinct()
        saved + Category.configurable.filterNot { it in saved }
    }); private set
    var hiddenCategories by mutableStateOf(prefs.getStringSet("hiddenCategories", emptySet())?.toSet().orEmpty()); private set
    fun setCategories(order: List<Category>, hidden: Set<String>) {
        categoryOrder = order; hiddenCategories = hidden
        prefs.edit { putString("categoryOrder", order.joinToString(",") { it.name }); putStringSet("hiddenCategories", hidden) }
    }
    var startRecent by mutableStateOf(prefs.getBoolean("startRecent",false)); private set
    fun setStartScreen(recent:Boolean){startRecent=recent;prefs.edit{putBoolean("startRecent",recent)}}
    var category by mutableStateOf<Category?>(if(startRecent)Category.Recent else null); private set
    var catalog by mutableStateOf<Catalog?>(null); private set
    var quickRecent by mutableStateOf<Catalog?>(null); private set
    var catalogUpdating by mutableStateOf(false); private set
    var catalogError by mutableStateOf<String?>(null); private set
    private var catalogJob: Job? = null
    private var catalogFast: CompletableDeferred<Unit>? = null
    private var loadedAt = 0L
    private var legacyUnindexed = emptyList<Entry>()
    private var reconcileAfterMutation = false
    var favorites by mutableStateOf(prefs.getStringSet("favorites", emptySet())?.toSet().orEmpty()); private set
    val recentTab get() = category == Category.Recent
    fun collection(c: Category) {
        closeSearch(); chosen.clear(); path.clear(); category = c
        refreshCatalog()
    }
    fun overview() { closeSearch(); chosen.clear(); path.clear(); category = null }
    fun refreshCatalog(force: Boolean = false, afterMutation: Boolean = false) {
        // Explicit refresh gestures/buttons join the existing work. Only an
        // actual app operation during a walk warrants one follow-up reconciliation.
        if (catalogJob?.isActive == true) {
            if (afterMutation) reconcileAfterMutation = true
            return
        }
        if (!force && catalog != null && android.os.SystemClock.elapsedRealtime() - loadedAt < 15_000) return
        val ready=CompletableDeferred<Unit>()
        catalogFast=ready
        catalogError=null;catalogUpdating=true
        val started=android.os.SystemClock.elapsedRealtime()
        catalogJob=viewModelScope.launch {
            try {
                val indexed=LocalFiles.indexedCatalog(getApplication())
                if(indexed!=null) {
                    val legacy=legacyUnindexed
                    val preview=withContext(Dispatchers.Default){indexedPreview(indexed,legacy)}
                    catalog=preview;quickRecent=preview.recentPreview()
                    android.util.Log.d("PolkaCatalog","fast rows=${preview.files.size} ms=${android.os.SystemClock.elapsedRealtime()-started}")
                    // Release the pull gesture on the newly published fast view;
                    // catalogUpdating remains true until the actual physical walk.
                    ready.complete(Unit)
                }else android.util.Log.d("PolkaCatalog","index unavailable; walking")
                // No index: keep the spinner until the real walk finishes. A
                // first-ever partial result helps populate the otherwise empty UI.
                val physical=LocalFiles.catalog(partialUpdates=indexed==null && catalog==null,onPartial={ partial ->
                    val recent=partial.recentPreview()
                    withContext(Dispatchers.Main){
                        catalog=partial;quickRecent=recent;legacyUnindexed=partial.files
                    }
                })
                val legacy=withContext(Dispatchers.Default){unindexedRows(physical,indexed)}
                legacyUnindexed=legacy
                catalog=physical;quickRecent=physical.recentPreview()
                loadedAt=android.os.SystemClock.elapsedRealtime()
                android.util.Log.d("PolkaCatalog","reconciled rows=${physical.files.size} ms=${loadedAt-started} partial=${physical.limited}")
            }
            catch(e:CancellationException){throw e}
            catch(e:Exception){catalogError=human(e);loadedAt=0}
            finally {
                ready.complete(Unit)
                if(kotlin.coroutines.coroutineContext[Job]?.isActive==true) {
                    catalogJob=null;catalogUpdating=false
                    if(reconcileAfterMutation){reconcileAfterMutation=false;refreshCatalog(true)}
                }
            }
        }
    }
    suspend fun refreshCatalogAndWait() {
        refreshCatalog(true)
        catalogFast?.await()
    }
    fun collectionEntries(c: Category): List<Entry>? = filterCollection(c, if(c==Category.Recent) quickRecent?:catalog else catalog,query,favorites,sort)
    companion object {
        fun filterCollection(c:Category,source:Catalog?,query:String?,favorites:Set<String>,sort:Sort):List<Entry>? {
            return collectionSelection(c,source,query,favorites,sort)
        }
    }
    fun favoriteSelected() {
        val keys = chosen.keys.toSet()
        val next = if (keys.all { it in favorites }) favorites - keys else favorites + keys
        favorites = next; prefs.edit { putStringSet("favorites", next) }; chosen.clear()
    }
    private fun migrateFavorite(old: String, new: String?) {
        val matching = favorites.filter { it == old || it.startsWith("$old/") }
        if (matching.isEmpty()) return
        favorites = (favorites - matching.toSet()) + matching.mapNotNull { p -> new?.let { it + p.removePrefix(old) } }
        prefs.edit { putStringSet("favorites", favorites) }
    }
    var host by mutableStateOf("Телефон"); private set
    val path = mutableStateListOf<Shelf>()
    val here get() = path.lastOrNull()
    var home by mutableStateOf<List<Place>>(emptyList()); private set
    /** Поиск с главного экрана идёт по всему ноутбуку. */
    val everywhere = Shelf("", "Весь телефон")
    private var hiddenThere by mutableStateOf(false)
    private var hiddenHere by mutableStateOf(if (prefs.contains("hidden")) prefs.getBoolean("hidden", false) else null)
    /** Пока на телефоне не решили иначе, скрытое показано так же, как в «Файлах» на телефоне. */
    val hidden get() = hiddenHere ?: hiddenThere
    fun toggleHidden() { hiddenHere = !hidden; prefs.edit { putBoolean("hidden", hiddenHere!!) } }
    var sort by mutableStateOf(Sort.entries.getOrElse(prefs.getInt("sort", 0)) { Sort.Time }); private set
    val chosen = mutableStateMapOf<String, Entry>()
    var note by mutableStateOf<Note?>(null)
    /** Файлы, которые ждут, в какую папку их положить: с телефона (uri) или на телефоне (адреса). */
    var incoming by mutableStateOf<List<Uri>>(emptyList())
    var carrying by mutableStateOf<Map<String, Entry>>(emptyMap())
    var query by mutableStateOf<String?>(null); private set
    var hits by mutableStateOf<List<Entry>?>(null); private set
    private var searchJob: Job? = null
    private data class Cached(val listing:Listing,val sort:Sort,val autoTiles:Boolean)
    private val ahead = object : LinkedHashMap<String, Cached>(48, .75f, true) { override fun removeEldestEntry(e: Map.Entry<String, Cached>) = size > 48 }
    private suspend fun prepared(addr:String):Cached {
        val l=LocalFiles.list(addr)
        while(true) {
            val order=sort
            val ready=withContext(Dispatchers.Default) {
                val entries=l.entries
                val autoTiles=entries.size>3 && entries.count { it.kind == Kind.IMAGE || it.kind == Kind.VIDEO } * 10 >= entries.size * 6
                Cached(l.copy(entries=entries.arranged(order)),order,autoTiles)
            }
            if(order==sort)return ready
        }
    }

    fun tell(text: String, action: String? = null, act: (() -> Unit)? = null) { note = Note(text, action, act) }
    private fun attempt(reconcileCatalog:Boolean=true,f: suspend () -> Unit) = viewModelScope.launch {
        try { f() } catch (e: CancellationException) { throw e } catch (e: Exception) { tell(human(e)) } finally { if (reconcileCatalog && (catalog != null || quickRecent != null || catalogUpdating)) refreshCatalog(true,afterMutation=true) }
    }
    private fun human(e: Throwable) = if (e is Refused) e.message!! else e.message ?: "Не удалось выполнить действие"

    suspend fun begin() {
        try { accept(LocalFiles.roots()) } catch (e: CancellationException) { throw e } catch (e: Exception) { tell(human(e)) }
    }
    private fun accept(r: Roots) {
        host = r.host; hiddenThere = r.hidden
        home = r.places.ifEmpty { r.roots.map { Place(it.name, it.id) } }
    }

    fun open(addr: String, name: String, origin: Float = .5f) {
        if (here?.addr == addr) return
        category = null
        path += Shelf(addr, name).also { s -> s.origin = origin; ahead[addr]?.takeIf { it.sort==sort }?.let { show(s, it) } }
        closeSearch()
    }
    /** Открыть место целиком, со всеми папками над ним: например, найденное поиском. */
    fun jump(addr: String) {
        val from = home.filter { addr == it.addr || addr.startsWith(it.addr + "/") }.maxByOrNull { it.addr.length } ?: return
        path.clear(); open(from.addr, from.name)
        var at = from.addr
        addr.removePrefix(from.addr).split('/').filter { it.isNotEmpty() }.forEach { at += "/$it"; open(at, it) }
    }
    val canUp get() = path.isNotEmpty()
    fun up() { if (canUp) path.removeAt(path.lastIndex) }
    fun upTo(s: Shelf) { while (path.last() !== s) path.removeAt(path.lastIndex) }

    private fun show(s: Shelf, cached: Cached) {
        val l=cached.listing
        s.autoTiles=cached.autoTiles
        val old = s.entries
        s.entries = l.entries; s.free = l.free; s.error = null
        if (old != null && old !== l.entries && old != l.entries) {
            val had = old.mapTo(HashSet()) { it.name }
            l.entries.filter { it.name !in had }.takeIf { it.size <= 12 }?.forEach { e ->
                s.fresh[e.name] = Unit
                viewModelScope.launch { delay(2200); s.fresh.remove(e.name) }
            }
            if(chosen.isNotEmpty()) {
                val now = l.entries.mapTo(HashSet()) { s.addr + "/" + it.name }
                chosen.keys.filter { it.startsWith(s.addr + "/") && it !in now }.forEach(chosen::remove)
            }
        }
    }

    /** Пока папка на экране, ноутбук сам говорит об изменениях; опросов по таймеру нет. */
    suspend fun live(s: Shelf) {
        try {
            LocalFiles.watch(s.addr).collectLatest {
                val l = prepared(s.addr)
                show(s,l); if(l.listing.entries.size<=20_000) ahead[s.addr] = l
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            s.error = human(e); s.entries = null
            if (e is Refused && e.code == 404 && here === s) { up(); tell("Этой папки больше нет") }
        }
    }
    private val peeking = HashSet<String>()
    fun peek(addr: String) {
        if (addr !in ahead && peeking.add(addr)) viewModelScope.launch {
            try { val l=prepared(addr);if(l.listing.entries.size<=20_000) ahead[addr] = l } catch (e: CancellationException) { throw e } catch (_: Exception) {} finally { peeking.remove(addr) }
        }
    }
    fun arrange(s: Sort) {
        if(sort==s)return
        sort=s;prefs.edit{putInt("sort",s.ordinal)}
        viewModelScope.launch {
            path.toList().forEach { p ->
                val before=p.entries ?: return@forEach
                val after=withContext(Dispatchers.Default){before.arranged(s)}
                if(sort==s && p.entries===before)p.entries=after
            }
            val oldHits=hits
            if(oldHits!=null) {
                val after=withContext(Dispatchers.Default){oldHits.arranged(s)}
                if(sort==s && hits===oldHits)hits=after
            }
        }
    }
    private val collectionLayout=mutableStateMapOf<Category,Boolean>()
    fun collectionTiles(c:Category):Boolean=collectionLayout[c] ?: prefs.getBoolean("cg:${c.name}",c in setOf(Category.Recent,Category.Images,Category.Video,Category.Camera,Category.Screens))
    fun toggleCollectionTiles(c:Category){val v=!collectionTiles(c);collectionLayout[c]=v;prefs.edit{putBoolean("cg:${c.name}",v)}}
    private val folderRefreshes = mutableMapOf<Shelf,Job>()
    fun refreshFolder(s:Shelf):Job {
        folderRefreshes[s]?.takeIf { it.isActive }?.let { return it }
        s.refreshing=true
        val job=attempt(reconcileCatalog=false) {
            try {
                val l=prepared(s.addr)
                if(here===s){show(s,l);ahead[s.addr]=l}
            } finally { s.refreshing=false;folderRefreshes.remove(s) }
        }
        folderRefreshes[s]=job
        return job
    }
    var tiled = mutableStateMapOf<String, Boolean>()
    fun tiles(s: Shelf): Boolean = tiled[s.addr] ?: run {
        if (prefs.contains("g:${s.addr}")) prefs.getBoolean("g:${s.addr}", false)
        else s.autoTiles
    }
    fun toggleTiles(s: Shelf) { val v = !tiles(s); tiled[s.addr] = v; prefs.edit { putBoolean("g:${s.addr}", v) } }

    fun startSearch() { query = ""; hits = null }
    fun closeSearch() { searchJob?.cancel(); query = null; hits = null }
    fun search(q: String) {
        query = q; searchJob?.cancel()
        if (category != null) { hits = null; return }
        if (q.isBlank()) { hits = null; return }
        val root = here?.addr ?: ""
        searchJob = viewModelScope.launch {
            delay(60)
            try {
                val raw=LocalFiles.find(root,q).entries
                while(true) {
                    val choice=sort;val showHidden=hidden
                    val ordered=withContext(Dispatchers.Default){raw.filter{showHidden||!it.hidden}.arranged(choice)}
                    if(sort==choice){hits=ordered;break}
                }
            } catch (e: CancellationException) { throw e } catch (e: IOException) { tell(human(e)) }
        }
    }

    fun toggle(addr: String, e: Entry) { if (chosen.remove(addr) == null) chosen[addr] = e }
    fun mkdir(name: String) { val s = here ?: return; attempt { LocalFiles.op("mkdir", s.addr, name.trim()) } }
    fun rename(addr: String, e: Entry, name: String) = attempt {
        LocalFiles.op("rename", addr, name.trim()); migrateFavorite(addr, addr.substringBeforeLast('/') + "/" + name.trim()); chosen.clear()
        val up = addr.substringBeforeLast('/')
        tell("Переименовано", "Вернуть") { attempt { LocalFiles.op("rename", "$up/${name.trim()}", e.name); migrateFavorite("$up/${name.trim()}", addr) } }
    }
    private suspend fun haul(op: String, addr: String, to: String, title: String): String {
        var id: Long? = null
        try { return LocalFiles.haul(op, addr, to) { d, t -> id = Transfers.within(id, title, d, t) } } finally { id?.let(Transfers::gone) }
    }
    fun trash(what: Map<String, Entry>) = attempt {
        val gone = ArrayList<Pair<String, String>>()
        try { for (a in what.keys.toList()) gone += a to haul("trash", a, "", "В корзину: ${what[a]!!.name}") } finally {
            chosen.clear()
            hits = hits?.filterNot { h -> gone.any { it.first == "${h.parent}/${h.name}" } }
            if (gone.isNotEmpty()) {
                val text = if (gone.size == 1) "«${what[gone[0].first]!!.name}» в корзине" else "${plural(gone.size, "вещь", "вещи", "вещей")} в корзине"
                tell(text, "Вернуть") { attempt { gone.forEach { (a, slot) -> haul("restore", a, slot, "Возвращаю ${a.substringAfterLast('/')}") } } }
            }
        }
    }
    fun carry() { carrying = chosen.toMap(); chosen.clear() }
    /** `keep` — оставить исходник на месте, то есть скопировать. */
    fun dropHere(keep: Boolean = false) {
        val s = here ?: return
        if (incoming.isNotEmpty()) { Transfers.upload(getApplication(), incoming, s.addr); incoming = emptyList(); return }
        val load = carrying; carrying = emptyMap()
        attempt {
            val moved = ArrayList<Pair<String, String>>()
            try {
                load.forEach { (a, e) ->
                    if (keep) moved += a to haul("copy", a, s.addr, "Копирую ${e.name}")
                    else if (a.substringBeforeLast('/') != s.addr) { val n = haul("move", a, s.addr, "Переношу ${e.name}"); moved += a to n; migrateFavorite(a, "${s.addr}/$n") }
                }
            } finally {
                if (moved.isNotEmpty() && keep) tell("Скопировано: ${moved.size}", "Убрать копию") { attempt { moved.forEach { (_, n) -> haul("trash", "${s.addr}/$n", "", n) } } }
                else if (moved.isNotEmpty()) tell("Перенесено: ${moved.size}", "Вернуть") {
                    attempt { moved.forEach { (a, n) ->
                        val up = a.substringBeforeLast('/'); val was = a.substringAfterLast('/')
                        val back = haul("move", "${s.addr}/$n", up, "Возвращаю $was")
                        if (back != was) LocalFiles.op("rename", "$up/$back", was)
                    } }
                }
            }
        }
    }
}
