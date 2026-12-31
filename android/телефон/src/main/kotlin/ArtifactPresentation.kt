package work.maister.polka.local

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.util.Locale

internal enum class ArtifactFace { Web, Report, Dashboard, Slides, Interactive, Model, Code }
internal data class ArtifactClaim(
    val identity: String? = null, val version: String? = null, val face: ArtifactFace? = null,
    val icon: String? = null, val preview: String? = null
)
private data class ArtifactVisual(val face:ArtifactFace,val claim:ArtifactClaim?,val bitmap:Bitmap?)

/** Only explicit metadata supplies a version; filenames and document text never do. */
internal object ArtifactPresentation {
    const val LIMIT=65536
    private val modelExtensions=setOf("glb","gltf","obj","fbx","stl","ply","blend","usdz","dae","3mf","step","stp","wrl","x3d")
    private val versionPattern=Regex("[\\p{L}\\p{N}][\\p{L}\\p{N}._+\\-]{0,31}")
    private fun scalar(j:JSONObject,key:String):String?=(j.opt(key) as? String)?.trim()?.takeIf{it.isNotEmpty()&&it.length<=512}
    private fun explicitVersion(value:String?)=value?.takeIf{versionPattern.matches(it)}
    private fun face(s:String?):ArtifactFace?=when(s?.lowercase(Locale.ROOT)){
        "web","html","page","website"->ArtifactFace.Web
        "report","document","article","essay","book"->ArtifactFace.Report
        "dashboard","chart","visualization","data"->ArtifactFace.Dashboard
        "slides","presentation","deck"->ArtifactFace.Slides
        "interactive","simulation","game","demo","tool"->ArtifactFace.Interactive
        "model","3d","3d-model","scene"->ArtifactFace.Model
        "code","notebook","script"->ArtifactFace.Code
        else->null
    }
    fun candidate(e:Entry)=!e.isFolder&&(e.kind==Kind.WEB||e.ext.lowercase(Locale.ROOT) in modelExtensions||e.ext.equals("ipynb",true))
    /** Small stable visual variation without claiming that the filename identifies provenance. */
    fun label(name:String):String {
        val words=name.substringBeforeLast('.').split(Regex("[^\\p{L}\\p{N}]+")).filter{it.isNotBlank()}
        return when {
            words.size>=2->(words[0].take(1)+words[1].take(1)).uppercase(Locale.ROOT)
            words.isNotEmpty()->words[0].take(2).uppercase(Locale.ROOT)
            else->"·"
        }
    }
    fun fallback(ext:String,head:String=""):ArtifactFace {
        val x=ext.lowercase(Locale.ROOT)
        if(x in modelExtensions)return ArtifactFace.Model
        if(x=="ipynb")return ArtifactFace.Code
        val h=head.lowercase(Locale.ROOT)
        return when{
            "three.js" in h||"three.min.js" in h||"@babylonjs" in h||"model-viewer" in h->ArtifactFace.Model
            "reveal.js" in h||"class=\"reveal\"" in h->ArtifactFace.Slides
            "plotly" in h||"chart.js" in h||"echarts" in h||"vega-lite" in h->ArtifactFace.Dashboard
            "<canvas" in h||"simulation" in h->ArtifactFace.Interactive
            "<article" in h||"<main class=\"report" in h->ArtifactFace.Report
            else->ArtifactFace.Web
        }
    }
    fun parseJson(raw:String,expectedName:String?=null):ArtifactClaim?=runCatching {
        require(raw.length<=LIMIT)
        val root=JSONObject(raw)
        if(expectedName!=null && scalar(root,"entry")!=expectedName) return null
        // Signed envelope is only a declaration until a trusted provenance verifier checks it.
        val observed=if(root.optString("schema")=="abyss.signed-passport/1")root.optJSONObject("observation")?:return null else root
        val p=observed.optJSONObject("presentation")?:observed
        val id=scalar(p,"artifact_id")?:scalar(observed,"artifact_id")
        val v=explicitVersion(scalar(p,"version"))
        val kind=face(scalar(p,"kind")?:scalar(p,"type"))
        val icon=scalar(p,"icon")
        val preview=scalar(p,"preview")
        ArtifactClaim(id,v,kind,icon,preview).takeIf{it.identity!=null||it.version!=null||it.face!=null||it.icon!=null||it.preview!=null}
    }.getOrNull()
    private val attribute=Regex("""([a-zA-Z][a-zA-Z0-9_:-]*)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""")
    fun parseHead(head:String):ArtifactClaim? {
        // Bounded inert HTML token scan. No WebView or script parser; text and comments cannot supply a meta tag.
        val fields=HashMap<String,String>()
        var pos=0
        var inHead=false
        while(pos<head.length){
            val open=head.indexOf('<',pos)
            if(open<0)break
            if(head.startsWith("<!--",open)){
                val close=head.indexOf("-->",open+4)
                if(close<0)break
                pos=close+3;continue
            }
            var end=open+1
            var quote:Char?=null
            while(end<head.length){
                val ch=head[end]
                if(quote!=null){if(ch==quote)quote=null}
                else if(ch=='\''||ch=='"')quote=ch
                else if(ch=='>')break
                end++
            }
            if(end>=head.length)break
            val token=head.substring(open+1,end).trimStart()
            pos=end+1
            val closing=token.startsWith('/')
            val name=token.removePrefix("/").takeWhile{it.isLetterOrDigit()||it=='-'}.lowercase(Locale.ROOT)
            if(name=="body"||closing&&name=="head")break
            if(name=="head"){inHead=true;continue}
            if(!closing&&name in setOf("script","style","title","textarea")){
                val match=Regex("</"+name+"\\s*>",RegexOption.IGNORE_CASE).find(head,pos)?:break
                pos=match.range.last+1;continue
            }
            if(inHead&&!closing&&name=="meta"&&token.length<=2048){
                val attrs=attribute.findAll(token).associate{it.groupValues[1].lowercase(Locale.ROOT) to it.groupValues.drop(2).firstOrNull(String::isNotEmpty).orEmpty()}
                val key=attrs["name"]?.lowercase(Locale.ROOT)?:continue
                if(key.startsWith("abyss:"))attrs["content"]?.takeIf{it.length<=512}?.let{fields.putIfAbsent(key.removePrefix("abyss:"),it)}
            }
        }
        return ArtifactClaim(fields["artifact_id"],explicitVersion(fields["version"]),face(fields["kind"]?:fields["type"]),fields["icon"],fields["preview"])
            .takeIf{it.identity!=null||it.version!=null||it.face!=null||it.icon!=null||it.preview!=null}
    }
    fun parseTail(tail:String):ArtifactClaim? {
        val prefix="\n<!-- AbyssProvenance:v1:"
        val suffix=" -->\n"
        val start=tail.lastIndexOf(prefix)
        if(start<0 || !tail.endsWith(suffix))return null
        return runCatching {
            val json=Base64.decode(tail.substring(start+prefix.length,tail.length-suffix.length),Base64.DEFAULT).toString(Charsets.UTF_8)
            parseJson(json)
        }.getOrNull()
    }
    // Explicit local relative paths only. Symlinks, absolute paths and upward traversal refused.
    fun imagePath(root:File,relative:String?):File? {
        if(relative.isNullOrBlank()||relative.length>512||relative.contains('\\')||relative.contains(':')||relative.any{it.code<32})return null
        val parts=relative.split('/')
        if(parts.any{it.isEmpty()||it=="."||it==".."||it.startsWith('.')})return null
        var current=root
        for(part in parts){
            current=File(current,part)
            if(Files.isSymbolicLink(current.toPath()))return null
        }
        if(current.extension.lowercase(Locale.ROOT) !in setOf("png","jpg","jpeg","webp"))return null
        return current.takeIf{it.isFile&&it.length() in 1..(8L*1024*1024)&&it.canonicalPath.startsWith(root.canonicalPath+File.separator)}
    }
}
private data class MetadataVisual(val face:ArtifactFace,val claim:ArtifactClaim?)
private val metadataCache=LruCache<String,MetadataVisual>(256)
private val metadataReads=Semaphore(2)
private val visualCache=object:LruCache<String,ArtifactVisual>(8*1024*1024){
    override fun sizeOf(key:String,value:ArtifactVisual)=512+(value.bitmap?.allocationByteCount?:0)
}
private fun bounded(file:File,tail:Boolean=false):String {
    RandomAccessFile(file,"r").use{
        val length=minOf(it.length(),ArtifactPresentation.LIMIT.toLong()).toInt()
        if(tail)it.seek(it.length()-length)
        val data=ByteArray(length);it.readFully(data)
        return data.toString(Charsets.UTF_8)
    }
}
private fun stat(file:File):String=if(file.isFile&&!Files.isSymbolicLink(file.toPath()))"${file.lastModified()}:${file.length()}" else "-"
private fun decodeArtifactImage(file:File):Bitmap?=runCatching{
    val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
    BitmapFactory.decodeFile(file.path,bounds)
    val w=bounds.outWidth;val h=bounds.outHeight
    if(w !in 1..8192||h !in 1..8192||w.toLong()*h>36_000_000)return null
    var sample=1
    while(maxOf(w,h)/sample>256)sample*=2
    BitmapFactory.decodeFile(file.path,BitmapFactory.Options().apply{inSampleSize=sample;inPreferredConfig=Bitmap.Config.ARGB_8888})
}.getOrNull()

private fun loadVisual(addr:String,e:Entry):ArtifactVisual {
    val fallback=ArtifactVisual(ArtifactPresentation.fallback(e.ext),null,null)
    return runCatching {
        val file=LocalFiles.file(addr)
        val folder=file.parentFile?:return fallback
        val sidecars=listOf(File(folder,file.name+".artifact.json"),File(folder,file.name+".provenance.json"),File(folder,file.name+".passport.json"),
            File(folder,file.nameWithoutExtension+".artifact.json"),File(folder,"artifact.json"),File(folder,"manifest.json"))
        val statKey=addr+"|"+e.mtime+":"+e.size+"|"+sidecars.joinToString("|",transform=::stat)
        val meta=metadataCache.get(statKey)?:run {
            // Provenance is optional and explicitly associated; bare manifest must identify this entry.
            var claim:ArtifactClaim?=null
            for((i,s) in sidecars.withIndex()){
                if(stat(s)=="-"||s.length()>ArtifactPresentation.LIMIT)continue
                val parsed=ArtifactPresentation.parseJson(bounded(s),if(i>=3)file.name else null)
                if(parsed!=null){claim=parsed;break}
            }
            val head=if(e.kind==Kind.WEB)bounded(file) else ""
            if(claim==null&&e.kind==Kind.WEB)claim=ArtifactPresentation.parseTail(bounded(file,true))?:ArtifactPresentation.parseHead(head)
            MetadataVisual(claim?.face?:ArtifactPresentation.fallback(e.ext,head),claim).also{metadataCache.put(statKey,it)}
        }
        val icon=ArtifactPresentation.imagePath(folder,meta.claim?.icon)
        val preview=ArtifactPresentation.imagePath(folder,meta.claim?.preview)
        val key=statKey+"|"+listOfNotNull(icon,preview).joinToString("|"){it.path+":"+stat(it)}
        visualCache.get(key)?.let{return it}
        val value=ArtifactVisual(meta.face,meta.claim,icon?.let(::decodeArtifactImage)?:preview?.let(::decodeArtifactImage))
        visualCache.put(key,value)
        value
    }.getOrDefault(fallback)
}
@Composable
internal fun ArtifactBadge(addr:String,e:Entry,dp:Int) {
    val t=LocalTones.current
    val initial=ArtifactVisual(ArtifactPresentation.fallback(e.ext),null,null)
    val loaded by produceState(initial,addr,e.mtime,e.size){
        value=initial
        value=withContext(Dispatchers.IO){metadataReads.withPermit{loadVisual(addr,e)}}
    }
    val (icon,color,label)=when(loaded.face){
        ArtifactFace.Web->Triple(Icons.code,Color(0xFF477DCA),"HTML")
        ArtifactFace.Report->Triple(Icons.book,Color(0xFF8D6B3B),"Документ")
        ArtifactFace.Dashboard->Triple(Icons.table,Color(0xFF328C83),"Данные")
        ArtifactFace.Slides->Triple(Icons.picture,Color(0xFFB06A3E),"Презентация")
        ArtifactFace.Interactive->Triple(Icons.play,Color(0xFF9175C9),"Интерактив")
        ArtifactFace.Model->Triple(Icons.cube,Color(0xFF7762CD),"3D-модель")
        ArtifactFace.Code->Triple(Icons.code,Color(0xFF437B60),"Код")
    }
    val identity=loaded.claim?.identity?:e.name
    val tone=((identity.hashCode() and 7)-3)*.018f
    val light=if(t.dark).15f else 0f
    val ink=color.copy(red=(color.red+tone+light).coerceIn(0f,1f),green=(color.green-tone/2+light).coerceIn(0f,1f),blue=(color.blue+tone/3+light).coerceIn(0f,1f))
    Box(Modifier.fillMaxSize().background(ink.copy(alpha=if(t.dark).10f else .08f)), contentAlignment=Alignment.Center){
        val bitmap=loaded.bitmap
        if(bitmap!=null)Image(bitmap.asImageBitmap(),label,Modifier.fillMaxSize(.82f),contentScale=ContentScale.Fit)
        else if(loaded.face==ArtifactFace.Web && loaded.claim?.face==null) {
            Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                Icon(icon,label,Modifier.fillMaxWidth(.48f).fillMaxHeight(.39f),tint=ink)
                Text(ArtifactPresentation.label(e.name),fontSize=if(dp==0)12.sp else 9.sp,lineHeight=12.sp,color=ink,fontWeight=FontWeight.SemiBold,maxLines=1)
            }
        } else Icon(icon,label,Modifier.fillMaxSize(.53f).offset(y=if(loaded.claim?.version!=null) (-3).dp else 0.dp),tint=ink)
        loaded.claim?.version?.let{version->
            Text(version,Modifier.align(Alignment.BottomEnd).padding(if(dp==0)4.dp else 2.dp)
                .background(t.card,RoundedCornerShape(5.dp)).padding(horizontal=3.dp,vertical=1.dp)
                .widthIn(max=if(dp==0)76.dp else 40.dp)
                .semantics{contentDescription="Заявленная версия: "+version},
                color=t.ink,fontSize=if(dp==0)10.sp else 8.sp,lineHeight=10.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
    }
}
