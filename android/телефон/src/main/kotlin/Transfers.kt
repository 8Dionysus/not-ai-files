package work.maister.polka.local

import android.content.Context
import android.content.Intent
import android.content.ClipData
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

enum class Way { Down, Up, Within }
data class Batch(val id:Long,val way:Way,val title:String,val done:Long=0,val total:Long=0,val speed:Long=0,
                 val files:Int=0,val finished:Boolean=false,val error:String?=null)
object Transfers {
    val list=MutableStateFlow<List<Batch>>(emptyList())
    private val ids=AtomicLong()
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val jobs=java.util.concurrent.ConcurrentHashMap<Long,Job>()
    private fun change(id:Long,f:(Batch)->Batch)=list.update{items->items.map{if(it.id==id)f(it)else it}}
    fun within(id:Long?,title:String,done:Long,total:Long):Long {
        val n=id?:ids.incrementAndGet().also { x->list.update{it+Batch(x,Way.Within,title)} }
        change(n){it.copy(done=done,total=total)};return n
    }
    fun gone(id:Long)=list.update{it.filterNot{it.id==id}}
    fun dismiss(id:Long)=gone(id)
    fun cancel(id:Long){jobs.remove(id)?.cancel();gone(id)}
    fun upload(c:Context,uris:List<Uri>,dir:String) {
        val id=ids.incrementAndGet();list.update{it+Batch(id,Way.Up,"Импорт: ${uris.size}")}
        jobs[id]=scope.launch {
            try {
                uris.forEachIndexed { i,u->
                    ensureActive()
                    val name=c.contentResolver.query(u,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{q->if(q.moveToFirst())q.getString(0) else null} ?: "Файл"
                    val clean=name.replace(Regex("[/\\p{Cntrl}]"),"_").trim().ifBlank{"Файл"}
                    val input=c.contentResolver.openInputStream(u)?:throw java.io.IOException("Не удалось открыть файл")
                    LocalFiles.importFile(dir,clean,input);change(id){it.copy(files=i+1)}
                }
                change(id){it.copy(finished=true)}
            } catch(e:CancellationException){throw e} catch(e:Exception){change(id){it.copy(finished=true,error=e.message?:"Ошибка импорта")}}
            finally{jobs.remove(id)}
        }
    }
}
fun mimeOf(name:String)=MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())?:"application/octet-stream"
private fun uriOf(c:Context,addr:String):Uri=FileProvider.getUriForFile(c,"work.maister.polka.local.files",LocalFiles.file(addr))
private const val APK_MIME="application/vnd.android.package-archive"
fun installerIntent(c:Context,addr:String):Intent {
    val uri=uriOf(c,addr)
    fun candidate(action:String):Intent? {
        val intent=Intent(action).setDataAndType(uri,APK_MIME)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val sys=c.packageManager.queryIntentActivities(intent,android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
            .filter{it.activityInfo.applicationInfo.flags and (android.content.pm.ApplicationInfo.FLAG_SYSTEM or android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)!=0}
        val activity=sys.firstOrNull{it.activityInfo.packageName=="com.google.android.packageinstaller"}
            ?:sys.firstOrNull{it.activityInfo.packageName.contains("packageinstaller")}
            ?:sys.firstOrNull() ?:return null
        return intent.setClassName(activity.activityInfo.packageName,activity.activityInfo.name).apply{clipData=ClipData.newRawUri("APK",uri)}
    }
    // ACTION_INSTALL_PACKAGE avoids third-party generic file receivers (e.g. Termux).
    return candidate(Intent.ACTION_INSTALL_PACKAGE) ?: candidate(Intent.ACTION_VIEW)
        ?: throw android.content.ActivityNotFoundException("No system package installer")
}
fun openApk(c:Context,addr:String) { c.startActivity(installerIntent(c,addr)) }
fun openElsewhere(c:Context,addr:String,name:String) {
    if(name.substringAfterLast('.',"").equals("apk",true)){openApk(c,addr);return}

    val i=Intent(Intent.ACTION_VIEW).setDataAndType(uriOf(c,addr),mimeOf(name)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    c.startActivity(Intent.createChooser(i,null))
}
fun shareOut(c:Context,what:List<Pair<String,Entry>>) {
    if(what.isEmpty()) return
    val uris=ArrayList(what.map{uriOf(c,it.first)})
    val types=what.map{mimeOf(it.second.name)}.distinct()
    val i=(if(uris.size==1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM,uris[0]) else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM,uris))
        .setType(types.singleOrNull()?:"*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    i.clipData=ClipData.newRawUri(null,uris[0]).apply{uris.drop(1).forEach{addItem(ClipData.Item(it))}}
    c.startActivity(Intent.createChooser(i,null))
}
