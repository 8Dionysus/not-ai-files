package work.maister.polka.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.media.ThumbnailUtils
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import kotlin.math.roundToInt

private val thumbs=object:LruCache<String,Bitmap>(24*1024*1024){
    override fun sizeOf(key:String,value:Bitmap)=value.allocationByteCount
}
private val decoder=Semaphore(3)
private val mediaDecoder=Semaphore(1)
private val previewWriter=Semaphore(1)
private val absent=LruCache<String,Boolean>(512)

/** Private, disposable cache. File version is part of the key; no full-size images are stored. */
private object PreviewDisk {
    private const val LIMIT=32L*1024*1024
    private var writes=0
    private fun directory(c:Context)=File(c.cacheDir,"previews-v2").apply{mkdirs()}
    private fun file(c:Context,key:String):File{
        val hex="0123456789abcdef";val hash=buildString(64){MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).forEach{b->val n=b.toInt() and 255;append(hex[n ushr 4]);append(hex[n and 15])}}
        return File(directory(c),hash+".thumb")
    }
    fun get(c:Context,key:String):Bitmap?=runCatching{
        val f=file(c,key)
        if(!f.isFile)null else BitmapFactory.decodeFile(f.path)?.also{f.setLastModified(System.currentTimeMillis())}
    }.getOrNull()
    fun put(c:Context,key:String,b:Bitmap,lossless:Boolean){
        runCatching {
            val dst=file(c,key)
            if(dst.isFile)return
            val temp=File.createTempFile("preview-",".tmp",dst.parentFile)
            try {
                val ok=temp.outputStream().use{b.compress(if(lossless)Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.WEBP_LOSSY,if(lossless)100 else 82,it)}
                if(ok)temp.renameTo(dst)
            }finally{temp.delete()}
            synchronized(this){
                if(++writes==1||writes%24==0){
                    val files=directory(c).listFiles().orEmpty().filter{it.name.endsWith(".thumb")}.sortedBy{it.lastModified()}
                    var total=files.sumOf{it.length()}
                    for(f in files){if(total<=LIMIT)break;val bytes=f.length();if(f.delete())total-=bytes}
                }
            }
        }
    }
}

private fun apkIcon(c:Context,file:File):Bitmap?{
    val pm=c.packageManager
    val app=pm.getPackageArchiveInfo(file.path,0)?.applicationInfo ?:return null
    app.sourceDir=file.path;app.publicSourceDir=file.path
    val drawable=app.loadIcon(pm)
    val bitmap=Bitmap.createBitmap(160,160,Bitmap.Config.ARGB_8888)
    val iw=drawable.intrinsicWidth.coerceAtLeast(1);val ih=drawable.intrinsicHeight.coerceAtLeast(1)
    val ratio=160f/maxOf(iw,ih);val w=(iw*ratio).roundToInt();val h=(ih*ratio).roundToInt()
    drawable.setBounds((160-w)/2,(160-h)/2,(160+w)/2,(160+h)/2)
    drawable.draw(Canvas(bitmap))
    return bitmap
}

private fun imagePreview(file:File):Bitmap=ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)){d,info,_->
    val w=info.size.width.coerceAtLeast(1);val h=info.size.height.coerceAtLeast(1)
    val ratio=minOf(1f,224f/minOf(w,h),512f/maxOf(w,h))
    d.setTargetSize((w*ratio).roundToInt().coerceAtLeast(1),(h*ratio).roundToInt().coerceAtLeast(1))
    d.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
}

private fun decode(c:Context,addr:String,e:Entry):Bitmap?=runCatching{
    val file=LocalFiles.file(addr);val size=Size(256,256)
    when(e.kind){
        Kind.APP -> apkIcon(c,file)
        Kind.IMAGE -> imagePreview(file)
        Kind.VIDEO -> ThumbnailUtils.createVideoThumbnail(file,size,null)
        Kind.AUDIO -> ThumbnailUtils.createAudioThumbnail(file,size,null)
        Kind.PDF -> ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY).use{fd->
            PdfRenderer(fd).use{pdf->
                if(pdf.pageCount==0)null else pdf.openPage(0).use{page->
                    val ratio=256f/maxOf(page.width,page.height)
                    Bitmap.createBitmap((page.width*ratio).toInt().coerceAtLeast(1),(page.height*ratio).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888).also{
                        it.eraseColor(android.graphics.Color.WHITE);page.render(it,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
            }
        }
        else -> null
    }
}.getOrNull()

@Composable
fun LocalThumbnail(addr:String,e:Entry,modifier:Modifier,ready:()->Unit){
    val c=LocalContext.current.applicationContext
    val key="v2:$addr:${e.mtime}:${e.size}:${e.kind}"
    val loaded by produceState<Pair<String,Bitmap?>?>(key to thumbs.get(key),key){
        value=key to thumbs.get(key)
        if(value?.second==null&&absent.get(key)!=true){
            val result=withContext(Dispatchers.IO){
                val heavy=e.kind in setOf(Kind.VIDEO,Kind.AUDIO,Kind.PDF)
                suspend fun load():Pair<Bitmap?,Boolean> = decoder.withPermit {
                    thumbs.get(key)?.let{return@withPermit it to false}
                    PreviewDisk.get(c,key)?.let{thumbs.put(key,it);return@withPermit it to false}
                    val decoded=decode(c,addr,e)
                    if(decoded!=null)thumbs.put(key,decoded)else absent.put(key,true)
                    decoded to (decoded!=null)
                }
                if(heavy)mediaDecoder.withPermit{load()}else load()
            }
            value=key to result.first
            // The first visible frame does not wait for compression or cache maintenance.
            if(result.second&&result.first!=null)withContext(Dispatchers.IO){previewWriter.withPermit{PreviewDisk.put(c,key,result.first!!,e.kind==Kind.APP||e.kind==Kind.PDF)}}
        }
    }
    val bitmap=loaded?.takeIf{it.first==key}?.second
    bitmap?.let{b->
        LaunchedEffect(b){ready()}
        Image(b.asImageBitmap(),null,modifier,contentScale=if(e.kind==Kind.APP)ContentScale.Fit else ContentScale.Crop)
    }
}
