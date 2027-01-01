package work.maister.polka.local

import androidx.compose.runtime.Immutable

@Immutable
class Item(val addr: String, val e: Entry)

/** Key by immutable snapshot identity rather than an O(n) List.equals on Main. */
class ListIdentity(private val source: List<Entry>?) {
    override fun equals(other: Any?) = other is ListIdentity && source === other.source
    override fun hashCode() = System.identityHashCode(source)
}

/** Filter first, then retain newest 500 for Recents before optional resorting. */
fun collectionSelection(c: Category, source: Catalog?, query: String?, favorites: Set<String>, sort: Sort,
                        checkCancelled: () -> Unit = {}): List<Entry>? {
    source ?: return null
    val q = query.orEmpty().trim().lowercase()
    val selected = ArrayList<Entry>(if (c == Category.Recent) minOf(500, source.files.size) else minOf(1024, source.files.size))
    for ((index, e) in source.files.withIndex()) {
        if (index and 255 == 0) checkCancelled()
        if (c.includes(e, favorites) && (q.isEmpty() || e.name.lowercase().contains(q))) {
            selected.add(e)
            if (c == Category.Recent && selected.size == 500) break
        }
    }
    checkCancelled()
    return if (sort == Sort.Time) selected else selected.arranged(sort)
}

/** Ready-to-render snapshot. One worker pass builds rows, groups and counts.
 * No disk queries or Compose state writes in this computation.
 * A plain class has reference equality: updates never compare all rows on Main.
 */
@Immutable
class ListPresentation(
    val all: List<Item>,
    val groups: Map<String, List<Item>>,
    val folders: Int,
    val dayGroups: Boolean,
    val folderAddress: String?
)
fun presentEntries(entries: List<Entry>?, folderAddress: String?, includeHidden: Boolean, groupDays: Boolean,
                   sort: Sort, checkCancelled: () -> Unit = {}): ListPresentation? {
    entries ?: return null
    val all = ArrayList<Item>(entries.size)
    val grouped = if (groupDays || sort == Sort.Type) LinkedHashMap<String, MutableList<Item>>() else null
    var folders = 0
    for ((index, e) in entries.withIndex()) {
        if (index and 255 == 0) checkCancelled()
        if (!includeHidden && e.hidden) continue
        val item = Item("${folderAddress ?: e.parent}/${e.name}", e)
        all.add(item)
        if (e.isFolder) folders++
        if (grouped != null) {
            val label = if (groupDays) dayGroup(e.mtime) else kindGroup(e.kind)
            grouped.getOrPut(label) { ArrayList() }.add(item)
        }
    }
    checkCancelled()
    return ListPresentation(all, grouped ?: mapOf("" to all), folders, groupDays, folderAddress)
}
