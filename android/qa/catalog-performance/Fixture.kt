package work.maister.polka.local

import java.lang.management.ManagementFactory
import java.security.MessageDigest

private fun synthetic(n: Int): List<Entry> {
    val extensions=listOf("kt","html","jpg","png","yaml","zip","pdf","glb","woff","csv","txt","apk","mp4","epub","rs","webm")
    val kinds=listOf(Kind.TEXT,Kind.WEB,Kind.IMAGE,Kind.IMAGE,Kind.TEXT,Kind.ARCHIVE,Kind.PDF,Kind.OTHER,Kind.OTHER,Kind.TEXT,Kind.TEXT,Kind.APP,Kind.VIDEO,Kind.OTHER,Kind.TEXT,Kind.VIDEO)
    val parents=listOf("storage/Download","storage/DCIM/Camera","storage/Pictures/Screenshots","storage/Android/media/org.telegram.messenger","storage/Documents","storage/Music")
    return (0 until n).map { i->Entry("файл-$i.${extensions[i%extensions.size]}",kinds[i%kinds.size],i*25L,1_800_000_000_000L-i*1000,parent=parents[i%parents.size]) }
}
private fun oldSelection(c:Category,source:Catalog,query:String?,favorites:Set<String>,sort:Sort):List<Entry>{
    val q=query.orEmpty().trim().lowercase()
    val l=source.files.asSequence().filter { c.includes(it,favorites) && (q.isEmpty() || it.name.lowercase().contains(q)) }
    val selected=if(c==Category.Recent)l.take(500).toList()else l.toList()
    return if(sort==Sort.Time)selected else selected.arranged(sort)
}
private fun testProjection() {
    val source=synthetic(1300)
    val catalog=Catalog(source)
    val favorites=source.take(200).mapTo(hashSetOf()){"${it.parent}/${it.name}"}
    for(cat in Category.entries)for(sort in Sort.entries)for(query in listOf(null,"  ФаЙл-1 ","impossible")){
        val selected=collectionSelection(cat,catalog,query,favorites,sort)!!
        check(selected==oldSelection(cat,catalog,query,favorites,sort))
        val days=cat==Category.Recent && sort==Sort.Time
        val shown=presentEntries(selected,null,true,days,sort)!!
        check(shown.all.map{it.e}==selected)
        check(shown.all.map{it.addr}==selected.map{"${it.parent}/${it.name}"})
        val groups=when { days->selected.groupBy{dayGroup(it.mtime)};sort==Sort.Type->selected.groupBy{kindGroup(it.kind)};else->mapOf("" to selected) }
        check(shown.groups.mapValues{(_,v)->v.map{it.e}}==groups)
        check(shown.groups.keys.toList()==groups.keys.toList())
        check(shown.folders==0)
    }
    // A recents name sort must not introduce older entries that were outside the newest 500.
    check(collectionSelection(Category.Recent,catalog,null,favorites,Sort.Name)!!.toSet()==source.take(500).toSet())
    val folder=listOf(Entry("A",Kind.FOLDER,parent="ignored"),Entry(".hidden",Kind.TEXT,parent="ignored"),Entry("B.apk",Kind.APP,parent="ignored"))
    val view=presentEntries(folder,"storage/folder",false,false,Sort.Type)!!
    check(view.all.map{it.addr}==listOf("storage/folder/A","storage/folder/B.apk") && view.folders==1)
    val address=view.all.first().addr;check(address===view.all.first().addr)
    check(view.groups.keys.toList()==listOf("Папки","APK"))
    check(presentEntries(folder,"storage/folder",true,false,Sort.Name)!!.all.size==3)
    check(presentEntries(null,"storage/new",false,false,Sort.Time)==null)
    check(ListIdentity(folder)==ListIdentity(folder))
    check(ListIdentity(folder)!=ListIdentity(folder.toList()))
    check(Catalog(source)!=Catalog(source))
    var checks=0
    try { presentEntries(source,null,true,false,Sort.Time){ if(++checks==2)error("cancel fixture") };error("Cancellation ignored") }
    catch(e:IllegalStateException){check(e.message=="cancel fixture")}
    checks=0
    try { collectionSelection(Category.Code,catalog,null,favorites,Sort.Time){ if(++checks==2)error("cancel fixture") };error("Cancellation ignored") }
    catch(e:IllegalStateException){check(e.message=="cancel fixture")}
    println("PASS: 228 category/sort/query combinations, exact selection/order/group keys, folder hidden/count, recents 500, identity and cancellation")
}
private fun testRefresh() {
    fun e(name:String,mtime:Long,size:Long=1)=Entry(name,Kind.TEXT,size,mtime,parent="storage/Download")
    val deletedIndexed=e("removed.txt",100)
    val renamedIndexed=e("old-name.txt",90)
    val legacy=e("unindexed.html",80)
    val removedLegacy=e("removed-legacy.txt",70)
    val collision=e("newly-indexed.txt",60)
    val formerIndex=Catalog(listOf(deletedIndexed,renamedIndexed))
    val formerWalk=Catalog(listOf(deletedIndexed,renamedIndexed,legacy,removedLegacy,collision))
    val carry=unindexedRows(formerWalk,formerIndex)
    check(carry==listOf(legacy,removedLegacy,collision))
    val freshCollision=e("newly-indexed.txt",110,22)
    val newIndex=Catalog(listOf(freshCollision,e("new-name.txt",105)))
    val preview=indexedPreview(newIndex,carry)
    check(preview.files==listOf(freshCollision,newIndex.files[1],legacy,removedLegacy))
    check(deletedIndexed !in preview.files && renamedIndexed !in preview.files)
    check(preview.files.count{it.name==collision.name}==1)
    val newUnindexed=e("new-unindexed.txt",115)
    val walked=Catalog(listOf(newUnindexed,freshCollision,newIndex.files[1],legacy))
    check(unindexedRows(walked,newIndex)==listOf(newUnindexed,legacy))
    check(removedLegacy !in walked.files)
    check(indexedPreview(Catalog(emptyList()),carry).files==carry)
    check(unindexedRows(walked,null)==walked.files)
    check(indexedPreview(Catalog(newIndex.files,true),carry).limited)
    check(Catalog(synthetic(1000),true).recentPreview().let{it.files.size==500&&it.limited})
    println("PASS: fast index refresh updates indexed deletions/renames, retains prior unindexed until physical reconciliation, deduplicates paths, supports empty/index-unavailable/limited cases")
}
fun main(args: Array<String>) {
    testRefresh()
    if("--refresh-only" in args)return
    testProjection()
    val rows=synthetic(200_000)
    val fav=rows.take(200).mapTo(hashSetOf()){"${it.parent}/${it.name}"}
    val hash=MessageDigest.getInstance("SHA-256")
    for(c in Category.entries){
        val count=rows.count{c.includes(it,fav)}
        hash.update("${c.name}:$count\n".toByteArray())
    }
    val digest=hash.digest().joinToString(""){"%02x".format(it)}
    check(digest=="f66c170e6644e933cb632258f6446a96f365dac7b792c21d7ec6b875a938a085"){"Category counts differ from 0.8.1 baseline"}
    println("PASS: 200,000 synthetic entries, all category counts match baseline $digest")
    if("--bench" !in args)return
    val mx=ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
    mx.isThreadAllocatedMemoryEnabled=true
    fun bench(c:Category){
        repeat(3){rows.count{c.includes(it,fav)}}
        val times=mutableListOf<Double>();val alloc=mutableListOf<Long>();var count=0
        repeat(7){
            val a=mx.getThreadAllocatedBytes(Thread.currentThread().threadId());val t=System.nanoTime()
            count=rows.count{c.includes(it,fav)}
            times.add((System.nanoTime()-t)/1e6);alloc.add(mx.getThreadAllocatedBytes(Thread.currentThread().threadId())-a)
        }
        println("${c.name} n=${rows.size} count=$count p50_ms=${times.sorted()[3]} p95_ms=${times.sorted().last()} allocated_p50_bytes=${alloc.sorted()[3]}")
    }
    bench(Category.Code);bench(Category.Models);bench(Category.Downloads)
}
