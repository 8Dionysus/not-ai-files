package work.maister.polka.local

import androidx.compose.runtime.Immutable
import java.text.Collator
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Immutable
data class Entry(
    val name: String = "",
    val kind: Int = 0,
    val size: Long = 0,
    val mtime: Long = 0,
    val count: Int = 0,
    val parent: String = "",
) {
    val hidden get() = name.startsWith('.')
    val isFolder get() = kind == Kind.FOLDER
    val ext get() = name.substringAfterLast('.', "")
    val pictured get() = kind == Kind.IMAGE || kind == Kind.VIDEO || kind == Kind.PDF || kind == Kind.AUDIO || (kind == Kind.APP && ext.equals("apk",true))
}

@Immutable
data class Listing(val entries: List<Entry> = emptyList(), val free: Long = 0)
data class Root(val id: String = "", val name: String = "")
data class Roots(val host: String = "", val roots: List<Root> = emptyList(),
    val places: List<Place> = emptyList(), val hidden: Boolean = false,
    val tailscale: String = "")
@Immutable
data class Place(val name: String = "", val addr: String = "", val role: Int = 0,
    val free: Long = 0, val total: Long = 0, val path: String = "")
object Role { const val BOOKMARK = 0; const val HOME = 1; const val DISK = 7 }

object Kind {
    const val OTHER = 0; const val FOLDER = 1; const val IMAGE = 2; const val VIDEO = 3; const val AUDIO = 4; const val PDF = 5
    const val TEXT = 6; const val DOCUMENT = 7; const val SHEET = 8; const val ARCHIVE = 9; const val APP = 10; const val WEB = 11
}

// Append Type: preserve existing stored ordinals.
enum class Sort(val label: String) { Time("Сначала новые"), Name("По алфавиту"), Size("Сначала большие"), Type("По типу и алфавиту") }
private val kindOrder = listOf(Kind.FOLDER,Kind.DOCUMENT,Kind.PDF,Kind.TEXT,Kind.WEB,Kind.SHEET,Kind.IMAGE,Kind.VIDEO,Kind.AUDIO,Kind.ARCHIVE,Kind.APP,Kind.OTHER)
fun kindGroup(kind:Int): String = when(kind) {
    Kind.FOLDER -> "Папки"; Kind.DOCUMENT -> "Документы"; Kind.PDF -> "PDF"
    Kind.TEXT -> "Текст и код"; Kind.WEB -> "HTML"; Kind.SHEET -> "Таблицы"
    Kind.IMAGE -> "Изображения"; Kind.VIDEO -> "Видео"; Kind.AUDIO -> "Аудио"
    Kind.ARCHIVE -> "Архивы"; Kind.APP -> "APK"; else -> "Другие файлы"
}

private val ru = Locale.forLanguageTag("ru")
private val abc = ThreadLocal.withInitial { Collator.getInstance(ru) }
private val digits = Regex("\\d+")

/** «Файл 2» раньше «Файл 10»: числа сравниваем как числа. */
val byName = Comparator<String> { a, b ->
    abc.get()!!.compare(a.replace(digits) { it.value.trimStart('0').padStart(12, '0') }, b.replace(digits) { it.value.trimStart('0').padStart(12, '0') })
}

fun List<Entry>.arranged(s: Sort): List<Entry> {
    if(s==Sort.Name || s==Sort.Type) {
        // Compute expensive natural-language/numeric collation keys once per entry.
        data class Named(val e:Entry,val key:java.text.CollationKey)
        val collator=abc.get()!!
        val keys=map { e->Named(e,collator.getCollationKey(e.name.replace(digits){it.value.trimStart('0').padStart(12,'0')})) }
        val letter=compareBy<Named>{it.key}.thenBy{it.e.name}
        val comparator=if(s==Sort.Type) compareBy<Named>{kindOrder.indexOf(it.e.kind).let{n->if(n<0)kindOrder.lastIndex else n}}.then(letter)
            else compareByDescending<Named>{it.e.isFolder}.then(letter)
        return keys.sortedWith(comparator).map{it.e}
    }
    val inner:Comparator<Entry> = if(s==Sort.Size) compareByDescending<Entry>{if(it.isFolder)it.count.toLong()else it.size} else compareByDescending{it.mtime}
    return sortedWith(compareByDescending<Entry>{it.isFolder}.then(inner))
}

fun size(b: Long): String = when {
    b < 1000 -> "$b Б"
    b < 1_000_000 -> "${b / 1000} КБ"
    b < 100_000_000 -> String.format(ru, "%.1f МБ", b / 1e6)
    b < 1_000_000_000 -> "${b / 1_000_000} МБ"
    else -> String.format(ru, "%.1f ГБ", b / 1e9)
}

fun plural(n: Int, one: String, few: String, many: String): String {
    val w = when { n % 100 in 11..14 -> many; n % 10 == 1 -> one; n % 10 in 2..4 -> few; else -> many }
    return "$n $w"
}

private val hm = DateTimeFormatter.ofPattern("HH:mm", ru)
private val dm = DateTimeFormatter.ofPattern("d MMM", ru)
private val dmy = DateTimeFormatter.ofPattern("d MMM yyyy", ru)
fun moment(ms: Long): String {
    val t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    val today = LocalDate.now()
    return when (t.toLocalDate()) {
        today -> "сегодня, ${hm.format(t)}"
        today.minusDays(1) -> "вчера, ${hm.format(t)}"
        else -> if (t.year == today.year) dm.format(t).trimEnd('.') else dmy.format(t)
    }
}

/** Длинное имя переносится по своим швам: после «_», «-», точки и перед заглавной, а не посреди слова. */
private val seams = Regex("(?<=[_.\\-])(?=[^_.\\-])|(?<=\\p{Ll})(?=\\p{Lu})")
fun String.breakable(): String {
    // Расширение держится за имя: «.jpg» отдельной строкой читался бы как обрывок.
    val tail = lastIndexOf('.').takeIf { it > 0 && length - it <= 6 } ?: length
    val stem = substring(0, tail).replace(seams, "\u200B")
    // Длинный хвост без швов (коды, хеши) иначе порвался бы внутри расширения: «.mp|3».
    val last = stem.length - stem.lastIndexOf('\u200B') - 1
    val cut = if (last > 8 && last + length - tail > 12) stem.dropLast(4) + "\u200B" + stem.takeLast(4) else stem
    return cut + substring(tail)
}

/** The category is virtual: every entry still carries its actual parent directory. */
/** Snapshot identity intentionally avoids walking up to 200k entries on Main for state/effect equality. */
@Immutable
class Catalog(val files: List<Entry>, val limited: Boolean = false)

/** Merge two descending-mtime catalogues. Physical entries take precedence on identical paths,
 * including when their timestamps differ. Equal timestamps preserve the existing stable order.
 * The caller supplies unique paths within each already sorted catalogue. */
fun mergeCatalog(physical: List<Entry>, indexed: List<Entry>, limit: Int = Int.MAX_VALUE): List<Entry> {
    val physicalKeys=physical.mapTo(HashSet(physical.size*2)){it.parent to it.name}
    val result=ArrayList<Entry>(minOf(limit,physical.size+indexed.size))
    var i=0;var j=0
    while(result.size<limit && (i<physical.size || j<indexed.size)) {
        // Drop indexed duplicates regardless of where their timestamp falls.
        while(j<indexed.size && (indexed[j].parent to indexed[j].name) in physicalKeys) j++
        if(i<physical.size && (j>=indexed.size || physical[i].mtime>=indexed[j].mtime)) result.add(physical[i++])
        else if(j<indexed.size) result.add(indexed[j++])
    }
    return result
}
/** Keep only physically observed rows missing from the latest available index.
 * If the index was unavailable, all observed rows are potential unindexed files.
 */
fun unindexedRows(physical: Catalog, indexed: Catalog?): List<Entry> {
    if (indexed == null) return physical.files
    val keys=indexed.files.mapTo(HashSet(indexed.files.size*2)){it.parent to it.name}
    return physical.files.filterNot { (it.parent to it.name) in keys }
}

/** Fast, provisional view: current index wins on path collisions; preserve the
 * unindexed rows from the previous walk until the next physical reconciliation.
 */
fun indexedPreview(indexed: Catalog, legacy: List<Entry>): Catalog =
    Catalog(mergeCatalog(indexed.files,legacy),indexed.limited)

fun Catalog.recentPreview(): Catalog = Catalog(files.take(500),limited)

private val codeExtensions = setOf("rs","kt","kts","java","py","c","cpp","h","hpp","cs","go","zig","lua","rb","php","js","jsx","ts","tsx","sh","bash","fish","ps1","sql","html","css","scss","json","toml","yaml","yml","xml","asm","wasm","ipynb")
private val booksExtensions = setOf("epub","fb2","mobi","azw","azw3","djvu","pdf","cbz","cbr")
private val tablesExtensions = setOf("csv","tsv","xls","xlsx","ods","parquet","feather")
private val modelsExtensions = setOf("blend","obj","fbx","glb","gltf","stl","ply","dae","usd","usdz","3mf","step","stp","iges","igs","3ds")
private val fontsExtensions = setOf("ttf","otf","woff","woff2","ttc")
enum class Category(val title: String, val kind: Int) {
    Documents("Документы", Kind.DOCUMENT), Images("Изображения", Kind.IMAGE),
    Video("Видео", Kind.VIDEO), Music("Музыка", Kind.AUDIO),
    Archives("Архивы", Kind.ARCHIVE), Apps("APK", Kind.APP),
    Downloads("Загрузки", Kind.SHEET), Favorites("Избранное", Kind.FOLDER),
    Screens("Снимки и записи экрана", Kind.IMAGE), Camera("Камера", Kind.IMAGE),
    Recorder("Диктофон", Kind.AUDIO), Telegram("Telegram", Kind.OTHER),
    Html("Артефакты", Kind.WEB), Code("Код", Kind.TEXT), Books("Электронные книги", Kind.DOCUMENT),
    Tables("Таблицы", Kind.SHEET), Models("3D-модели", Kind.OTHER),
    Fonts("Шрифты", Kind.OTHER), Recent("Недавние", Kind.OTHER);
    companion object {
        val configurable get() = entries.filter { it != Recent }
    }
    fun includes(e: Entry, favorites: Set<String>): Boolean {
        val media = e.kind == Kind.IMAGE || e.kind == Kind.VIDEO
        if (this == Recent) return e.mtime > 0
        if (this == Favorites) return "${e.parent}/${e.name}" in favorites
        if (this == Documents) return when(e.kind) { Kind.DOCUMENT, Kind.SHEET, Kind.PDF, Kind.TEXT, Kind.WEB -> true; else -> false }
        if (this == Images) return e.kind == Kind.IMAGE
        if (this == Video) return e.kind == Kind.VIDEO
        if (this == Music) return e.kind == Kind.AUDIO
        if (this == Archives) return e.kind == Kind.ARCHIVE
        if (this == Apps) return e.kind == Kind.APP
        val ext = e.ext.lowercase(Locale.ROOT)
        if (this == Html) return e.kind == Kind.WEB
        if (this == Code) return ext in codeExtensions
        if (this == Books) return ext in booksExtensions
        if (this == Tables) return ext in tablesExtensions
        if (this == Models) return ext in modelsExtensions
        if (this == Fonts) return ext in fontsExtensions
        val components = e.parent.lowercase(Locale.ROOT).split('/')
        val name = e.name.lowercase(Locale.ROOT)
        return when (this) {
            Documents -> false
            Images -> e.kind == Kind.IMAGE
            Video -> e.kind == Kind.VIDEO
            Music -> e.kind == Kind.AUDIO
            Archives -> e.kind == Kind.ARCHIVE
            Apps -> e.kind == Kind.APP
            Downloads -> components.any { it == "download" || it == "downloads" || it == "bluetooth" || it == "nearby share" || it == "quick share" }
            Favorites -> "${e.parent}/${e.name}" in favorites
            Screens -> media && (components.any { it.contains("screenshot") || it.contains("screenrecord") || it == "screen recorder" } || name.startsWith("screenshot") || name.startsWith("screenrecord"))
            Camera -> media && components.contains("dcim") && !Screens.includes(e, favorites)
            Recorder -> e.kind == Kind.AUDIO && components.any { it.contains("sound_recorder") || it.contains("soundrecorder") || it.contains("recording") || it == "recorder" || it == "voice recorder" }
            Telegram -> components.any { it == "telegram" || it.startsWith("org.telegram.") || it == "telegram x" }
            Recent -> e.mtime > 0
            Html, Code, Books, Tables, Models, Fonts -> false
        }
    }
}
fun dayGroup(ms: Long): String {
    val d = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
    val today = LocalDate.now()
    return when (d) { today -> "Сегодня"; today.minusDays(1) -> "Вчера"; else -> dmy.format(d) }
}
