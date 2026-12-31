package work.maister.polka.local

import android.content.ContentResolver
import android.content.Context
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.os.FileObserver
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class Refused(val code: Int, message: String) : IOException(message)

/** Direct shared-storage backend. No network stack, no daemon, no elevated access. */
object LocalFiles {
    private const val ROOT = "storage"
    private const val TRASH = ".PolkaTrash"
    private const val TEMP = ".polka-tmp-"
    private val base get() = Environment.getExternalStorageDirectory().canonicalFile
    private val mutation = Mutex()
    private fun reject(msg: String): Nothing = throw Refused(403, msg)

    fun file(addr: String): File {
        if (!Environment.isExternalStorageManager()) reject("Нет разрешения на доступ к файлам")
        val parts = addr.split('/')
        if (parts.firstOrNull() != ROOT || parts.drop(1).any { it.isEmpty() || it == "." || it == ".." || it.startsWith(TEMP) }) reject("Некорректный путь")
        if (parts.drop(1).take(2).let { it.size == 2 && it[0].equals("Android", true) && it[1].lowercase() in setOf("data", "obb") }) reject("Закрытая папка Android")
        val root = base
        val f = parts.drop(1).fold(root) { p, n -> File(p, n) }.canonicalFile
        if (f != root && !f.path.startsWith(root.path + File.separator)) reject("Путь вне общего хранилища")
        val rel = f.relativeTo(root).invariantSeparatorsPath.lowercase()
        if (rel == "android/data" || rel.startsWith("android/data/") || rel == "android/obb" || rel.startsWith("android/obb/")) reject("Закрытая папка Android")
        return f
    }
    private fun addr(f: File) = ROOT + if (f == base) "" else "/" + f.relativeTo(base).invariantSeparatorsPath
    private fun directory(a: String): File = file(a).also { if (!it.isDirectory) throw Refused(404, "Папка недоступна") }
    private fun valid(n: String): String {
        if (n.isBlank() || n == "." || n == ".." || n == TRASH || '/' in n || n.startsWith(TEMP) || n.any { it.code < 32 }) reject("Недопустимое имя")
        return n
    }
    private fun listed(f: File) = !f.name.startsWith(TEMP) && f.name != TRASH && !Files.isSymbolicLink(f.toPath()) &&
        !(f.parentFile?.name.equals("Android", true) && f.name.lowercase() in setOf("data", "obb"))
    fun kind(f: File): Int = if (f.isDirectory) Kind.FOLDER else kindName(f.name)
    private fun kindName(name: String): Int = when (name.substringAfterLast('.', "").lowercase()) {
        "jpg","jpeg","png","webp","gif","heic","heif","bmp","avif","tiff" -> Kind.IMAGE
        "mp4","mkv","webm","avi","mov","m4v","3gp" -> Kind.VIDEO
        "mp3","m4a","flac","aac","wav","ogg","opus","amr","awb","m4b","wma","aiff" -> Kind.AUDIO
        "pdf" -> Kind.PDF
        "txt","md","json","toml","yaml","yml","rs","kt","py","c","cpp","h","js","ts","css","log","xml","sh","ini","csv" -> Kind.TEXT
        "html","htm" -> Kind.WEB
        "doc","docx","odt","rtf","epub","ppt","pptx" -> Kind.DOCUMENT
        "xls","xlsx","ods" -> Kind.SHEET
        "zip","rar","7z","tar","gz","xz","bz2","zst","tgz","lz4" -> Kind.ARCHIVE
        "apk","apks","xapk" -> Kind.APP
        else -> Kind.OTHER
    }
    private fun entry(f: File) = Entry(f.name, kind(f), if (f.isDirectory) 0 else f.length(), f.lastModified(), -1, addr(f.parentFile ?: base))
    suspend fun roots(): Roots = withContext(Dispatchers.IO) {
        val r = file(ROOT)
        val places = listOf(Triple("Загрузки","Download",6), Triple("Документы","Documents",2), Triple("Изображения","Pictures",4),
            Triple("Камера","DCIM",4), Triple("Видео","Movies",5), Triple("Музыка","Music",3))
            .filter { File(r,it.second).isDirectory }.map { Place(it.first, "$ROOT/${it.second}", it.third) }
        val trash = File(r, TRASH)
        Roots("Телефон", listOf(Root(ROOT,"Внутренняя память")), places + (if (trash.isDirectory) listOf(Place("Корзина", "$ROOT/$TRASH", Role.BOOKMARK)) else emptyList()) +
            Place("Внутренняя память",ROOT,Role.DISK,r.usableSpace,r.totalSpace))
    }
    private fun inspect(f: File, parent: String): Entry? {
        if (f.name.startsWith(TEMP) || f.name == TRASH ||
            (f.parentFile?.name.equals("Android", true) && f.name.lowercase() in setOf("data","obb"))) return null
        val st = try { Files.readAttributes(f.toPath(), BasicFileAttributes::class.java,LinkOption.NOFOLLOW_LINKS) }
            catch (_: IOException) { return null } catch (_: SecurityException) { return null }
        if (st.isSymbolicLink || (!st.isDirectory && !st.isRegularFile)) return null
        return Entry(f.name,if(st.isDirectory) Kind.FOLDER else kindName(f.name),if(st.isDirectory) 0 else st.size(),st.lastModifiedTime().toMillis(),-1,parent)
    }
    suspend fun list(a: String): Listing = withContext(Dispatchers.IO) {
        val start=android.os.SystemClock.elapsedRealtime()
        val dir = directory(a)
        val files = dir.listFiles() ?: throw Refused(403,"Нет доступа к папке")
        val entries=ArrayList<Entry>(files.size)
        for(f in files) { ensureActive();inspect(f,a)?.let(entries::add) }
        Log.d("PolkaCatalog","folder rows=${entries.size} ms=${android.os.SystemClock.elapsedRealtime()-start}")
        Listing(entries,dir.usableSpace)
    }
    fun watch(a: String) = callbackFlow {
        val dir = directory(a)
        val watcher = object : FileObserver(dir, FileObserver.CREATE or FileObserver.DELETE or FileObserver.MOVED_FROM or FileObserver.MOVED_TO or FileObserver.CLOSE_WRITE or FileObserver.ATTRIB or FileObserver.DELETE_SELF or FileObserver.MOVE_SELF) {
            override fun onEvent(event: Int, path: String?) { trySend(Unit) }
        }
        watcher.startWatching(); trySend(Unit); awaitClose { watcher.stopWatching() }
    }.conflate().flowOn(Dispatchers.IO)
    suspend fun find(a: String, q: String): Listing = withContext(Dispatchers.IO) {
        val start = directory(a.ifBlank { ROOT }); val terms = q.lowercase().trim().split(Regex("\\s+")).filter(String::isNotBlank)
        val root=base
        val result = ArrayList<Entry>(); val queue = ArrayDeque<File>(); queue.add(start)
        var walked = 0
        while (queue.isNotEmpty() && result.size < 500 && walked < 100_000) {
            ensureActive()
            val dir=queue.removeFirst()
            val parent=ROOT+if(dir==root) "" else "/"+dir.relativeTo(root).invariantSeparatorsPath
            for (f in dir.listFiles().orEmpty()) {
                ensureActive()
                if (++walked > 100_000) break
                val e=inspect(f,parent) ?: continue
                if (terms.all { e.name.lowercase().contains(it) }) result.add(e)
                if (e.isFolder && !e.hidden) queue.add(f)
                if(result.size >= 500 || walked >= 100_000) break
            }
        }
        Listing(result)
    }
    /** First paint: Android's indexed rows, not a walk across the entire storage. */
    suspend fun indexedRecent(context: Context): Catalog? = indexed(context,500)
    suspend fun indexedCatalog(context: Context): Catalog? = indexed(context,200_000)
    private suspend fun indexed(context: Context, limit: Int): Catalog? = withContext(Dispatchers.IO) {
        val started = android.os.SystemClock.elapsedRealtime()
        val root = directory(ROOT)
        val prefix = root.path + File.separator
        val projection = arrayOf("_data", "_size", "date_modified")
        val arguments = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "_data LIKE ? AND (format IS NULL OR format != ?)")
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf("$prefix%", "12289"))
            putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf("date_modified"))
            putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
            putInt(ContentResolver.QUERY_ARG_LIMIT, if(limit==500) 1000 else limit+1)
        }
        val result = ArrayList<Entry>()
        try {
            context.contentResolver.query(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), projection, arguments, null)?.use { cursor ->
                while (cursor.moveToNext() && result.size < limit) {
                    ensureActive()
                    val path = cursor.getString(0) ?: continue
                    if (!path.startsWith(prefix)) continue
                    val relative = path.removePrefix(prefix)
                    val parts = relative.split('/')
                    if (parts.any { it.isEmpty() || it.startsWith('.') }) continue
                    if (parts.size > 2 && parts[0].equals("Android",true) && parts[1].lowercase() in setOf("data","obb")) continue
                    val name = parts.last()
                    val parent = ROOT + if (parts.size == 1) "" else "/" + parts.dropLast(1).joinToString("/")
                    result.add(Entry(name,kindName(name),cursor.getLong(1).coerceAtLeast(0),cursor.getLong(2)*1000,-1,parent))
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { return@withContext null }
        Log.d("PolkaCatalog","index limit=$limit rows=${result.size} ms=${android.os.SystemClock.elapsedRealtime()-started}")
        if(result.isEmpty()) null else Catalog(result.distinctBy { it.parent+"/"+it.name }.sortedByDescending { it.mtime }, result.size>=200_000)
    }
    /** Full catalogue uses one no-follow stat per file, with a cached canonical root. */
    suspend fun catalog(partialUpdates: Boolean = true, onRecent: suspend (Catalog) -> Unit = {}, onPartial: suspend (Catalog) -> Unit = {}): Catalog = withContext(Dispatchers.IO) {
        val started = android.os.SystemClock.elapsedRealtime()
        val root = directory(ROOT)
        val result = ArrayList<Entry>()
        val queue = ArrayDeque<File>(); queue.add(root)
        var walked = 0
        var lastPreview = started
        var lastPartial = started
        var topChanged = false
        val top = java.util.PriorityQueue<Entry>(compareBy { it.mtime })
        while (queue.isNotEmpty() && walked < 200_000) {
            ensureActive()
            val dir = queue.removeFirst()
            val relative = dir.relativeTo(root).invariantSeparatorsPath
            val parent = ROOT + if (dir == root) "" else "/$relative"
            for (f in dir.listFiles().orEmpty()) {
                ensureActive()
                if (f.name.startsWith('.') || (dir.name.equals("Android",true) && f.name.lowercase() in setOf("data","obb"))) continue
                if (++walked > 200_000) break
                val attrs = try { Files.readAttributes(f.toPath(), BasicFileAttributes::class.java,LinkOption.NOFOLLOW_LINKS) } catch (_: IOException) { continue } catch (_: SecurityException) { continue }
                if (attrs.isSymbolicLink) continue
                if (attrs.isDirectory) queue.add(f)
                else if(attrs.isRegularFile) {
                    val e = Entry(f.name,kindName(f.name),attrs.size(),attrs.lastModifiedTime().toMillis(),-1,parent)
                    result.add(e)
                    if(top.size<500) { top.add(e);topChanged=true } else if(e.mtime>(top.peek()?.mtime?:0)) { top.poll();top.add(e);topChanged=true }
                }
            }
            val now = android.os.SystemClock.elapsedRealtime()
            if(topChanged && now-lastPreview>500) {
                topChanged=false;lastPreview=now; onRecent(Catalog(top.toList().sortedByDescending { it.mtime }))
            }
            if(partialUpdates && result.isNotEmpty() && now-lastPartial>1000) {
                lastPartial=now; onPartial(Catalog(result.sortedByDescending { it.mtime }))
            }
        }
        Log.d("PolkaCatalog","walk files=${result.size} ms=${android.os.SystemClock.elapsedRealtime()-started}")
        Catalog(result.sortedByDescending { it.mtime }, walked >= 200_000)
    }
    private fun movable(a: String): File = file(a).also { if (a==ROOT || a=="$ROOT/$TRASH" || !it.exists()) reject("Этот объект нельзя переместить") }
    private fun newName(parent: File, n: String): File {
        var f=File(parent,valid(n)); if (!f.exists()) return f
        val stem=n.substringBeforeLast('.',n);val ext=if(stem==n) "" else "."+n.substringAfterLast('.')
        var i=2; while(f.exists()) { f=File(parent,"$stem ($i)$ext"); i++ }; return f
    }
    private fun move(from: File, to: File) {
        if (!to.parentFile!!.isDirectory || to.exists() || to.path.startsWith(from.path+File.separator)) reject("Нельзя перенести сюда")
        Files.move(from.toPath(),to.toPath())
    }
    suspend fun op(action: String, a: String, n: String) = withContext(Dispatchers.IO) {
        mutation.withLock { when(action) {
            "mkdir" -> if(!File(directory(a),valid(n)).mkdir()) reject("Папка уже есть или недоступна")
            "rename" -> { val f=movable(a); if(f.name!=n) move(f,File(f.parentFile,valid(n))) }
            else -> reject("Неизвестная операция")
        } }
    }
    private suspend fun copy(from: File, to: File, progress: (Long,Long)->Unit) {
        val ctx=kotlin.coroutines.coroutineContext
        val stage=File(to.parentFile,TEMP+UUID.randomUUID())
        var done=0L
        suspend fun walk(src: File,dst: File) {
            ctx.ensureActive()
            if (Files.isSymbolicLink(src.toPath())) reject("Символические ссылки не копируются")
            if (src.isDirectory) {
                if(!dst.mkdir()) reject("Не удалось создать папку")
                for (child in src.listFiles() ?: reject("Нет доступа к папке")) {
                    if(!listed(child)) reject("В папке есть недоступные элементы")
                    walk(child, File(dst,child.name))
                }
            } else {
                src.inputStream().use { input -> dst.outputStream().use { out ->
                    val buf=ByteArray(128*1024); while(true) { ctx.ensureActive(); val n=input.read(buf); if(n<0) break; out.write(buf,0,n);done+=n;progress(done,if(from.isFile) from.length() else 0) }
                    out.fd.sync()
                } }
            }
        }
        try { walk(from,stage);move(stage,to) } finally { if(stage.exists()) stage.deleteRecursively() }
    }
    suspend fun haul(action: String,a: String,to: String,progress:(Long,Long)->Unit): String = withContext(Dispatchers.IO) {
        mutation.withLock { when(action) {
            "trash" -> {
                if(a.startsWith("$ROOT/$TRASH/")) reject("Файл уже в корзине")
                val f=movable(a);val dir=File(base,TRASH);if(!dir.isDirectory&&!dir.mkdir()) reject("Корзина недоступна")
                val dst=newName(dir,f.name);move(f,dst);dst.name
            }
            "restore" -> {
                val dst=file(a);val src=File(File(base,TRASH),valid(to));move(src,dst);dst.name
            }
            "copy","move" -> {
                val f=movable(a);val dir=directory(to)
                if(dir==f||dir.path.startsWith(f.path+File.separator)) reject("Нельзя поместить папку в себя")
                val dst=newName(dir,f.name);if(action=="copy") copy(f,dst,progress) else move(f,dst);dst.name
            }
            else -> reject("Неизвестная операция")
        } }
    }
    suspend fun importFile(a:String,n:String,input:InputStream) = withContext(Dispatchers.IO) {
        mutation.withLock {
            val dir=directory(a);val dst=newName(dir,valid(n));val tmp=File(dir,TEMP+UUID.randomUUID())
            try { input.use { i -> tmp.outputStream().use { o -> val buf=ByteArray(128*1024);while(true){ensureActive();val count=i.read(buf);if(count<0)break;o.write(buf,0,count)};o.fd.sync() } };move(tmp,dst) }
            finally { if(tmp.exists()) tmp.delete() }
        }
    }
}
