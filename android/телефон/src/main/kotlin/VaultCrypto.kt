package work.maister.polka.local

import java.io.*
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Versioned, bounded encrypted object format. No Android/UI dependencies. */
internal object VaultCrypto {
    const val CHUNK = 256 * 1024
    const val MAX_META = 16 * 1024
    const val MAX_FILES = 100_000
    const val KDF_ITERATIONS = 600_000
    private val random = SecureRandom()
    private val objectMagic = "PVOBJ001".toByteArray(Charsets.US_ASCII)
    private val endMagic = "PVEND001".toByteArray(Charsets.US_ASCII)
    private val backupMagic = "PVBAK001".toByteArray(Charsets.US_ASCII)
    private const val HEADER = 24L
    private const val TRAILER = 12L
    private const val OVERHEAD = 32L // length, nonce, GCM tag
    private const val MAX_OBJECT = 1L shl 40 // 1 TiB; prevents hostile arithmetic overflow

    fun randomBytes(n:Int)=ByteArray(n).also(random::nextBytes)
    fun idBytes(id:UUID)=ByteBuffer.allocate(16).putLong(id.mostSignificantBits).putLong(id.leastSignificantBits).array()
    private fun idFrom(bytes:ByteArray)=ByteBuffer.wrap(bytes).let{UUID(it.long,it.long)}
    private fun hmac(key:ByteArray, data:ByteArray):ByteArray = Mac.getInstance("HmacSHA256").run{
        init(SecretKeySpec(key,"HmacSHA256"));doFinal(data)
    }
    private fun derive(master:ByteArray,salt:ByteArray,domain:String):ByteArray {
        val prk=hmac(salt,master)
        return try {hmac(prk,("polka-vault/1/"+domain).toByteArray(Charsets.UTF_8)+byteArrayOf(1))}
        finally{prk.fill(0)}
    }
    private fun aad(id:ByteArray, domain:Int, seq:Long=0L,length:Int=0)=ByteBuffer.allocate(8+16+1+8+4)
        .put(objectMagic).put(id).put(domain.toByte()).putLong(seq).putInt(length).array()
    fun seal(key:ByteArray,plain:ByteArray,aad:ByteArray):ByteArray {
        val nonce=randomBytes(12)
        val c=Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE,SecretKeySpec(key,"AES"),GCMParameterSpec(128,nonce));c.updateAAD(aad)
        return nonce+c.doFinal(plain)
    }
    fun open(key:ByteArray,blob:ByteArray,aad:ByteArray):ByteArray {
        require(blob.size>=28)
        val c=Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE,SecretKeySpec(key,"AES"),GCMParameterSpec(128,blob,0,12));c.updateAAD(aad)
        return c.doFinal(blob,12,blob.size-12)
    }
    data class Entry(val id:UUID,val name:String,val mime:String,val size:Long,val created:Long,val chunks:Long)
    data class Directory(val entries:List<Entry>,val damaged:Int)
    private data class Layout(val entry:Entry,val dataEnd:Long)
    private fun safeName(name:String):String {
        require(name.isNotBlank() && name.length<=1024 && name.none{it=='\u0000'||it=='/'||it=='\\'||it.isISOControl()} && name!="." && name!=".."){"Invalid file name"}
        return name
    }
    private fun encodeMeta(e:Entry):ByteArray=ByteArrayOutputStream().also { bytes ->
        DataOutputStream(bytes).use { d -> d.writeUTF(safeName(e.name));d.writeUTF(e.mime.take(256));d.writeLong(e.size);d.writeLong(e.created);d.writeLong(e.chunks) }
    }.toByteArray().also{require(it.size<=MAX_META)}
    private fun decodeMeta(raw:ByteArray,id:UUID):Entry=DataInputStream(ByteArrayInputStream(raw)).use { d ->
        val e=Entry(id,safeName(d.readUTF()),d.readUTF(),d.readLong(),d.readLong(),d.readLong())
        require(d.read()==-1 && e.mime.length<=256 && e.size in 0..MAX_OBJECT)
        require(e.chunks==(e.size+CHUNK-1)/CHUNK)
        e
    }
    private fun fill(input:InputStream,buf:ByteArray,guard:()->Unit):Int {
        var n=0
        while(n<buf.size){
            guard()
            val got=input.read(buf,n,buf.size-n)
            if(got<0)break
            if(got==0){val byte=input.read();if(byte<0)break;buf[n++]=byte.toByte()}else n+=got
        }
        return n
    }
    private fun exact(input:DataInput, size:Int):ByteArray=ByteArray(size).also{input.readFully(it)}
    private fun ensureMagic(input:DataInput,magic:ByteArray){require(exact(input,magic.size).contentEquals(magic)){"Invalid vault format"}}
    fun objectFile(dir:File,id:UUID)=File(dir,id.toString()+".pv")
    private fun moveNew(from:File,to:File){
        require(!to.exists()){"Object already exists"}
        Files.move(from.toPath(),to.toPath(),StandardCopyOption.ATOMIC_MOVE)
    }
    fun import(dir:File,master:ByteArray,input:InputStream,name:String,mime:String,expected:Long=-1L,guard:()->Unit={}):Entry {
        require(dir.isDirectory);safeName(name);require(expected in -1..MAX_OBJECT)
        val id=UUID.randomUUID();val bytes=idBytes(id)
        val dataKey=derive(master,bytes,"data")
        val metaKey=derive(master,bytes,"meta")
        val part=File.createTempFile(".pending-", ".pv",dir)
        val buf=ByteArray(CHUNK)
        var total=0L;var chunks=0L
        try{
            val entry=FileOutputStream(part).use { file ->
                val d=DataOutputStream(BufferedOutputStream(file))
                d.write(objectMagic);d.write(bytes)
                while(true){
                    val n=fill(input,buf,guard)
                    if(n==0)break
                    val plain=buf.copyOf(n)
                    val sealed=try{seal(dataKey,plain,aad(bytes,1,chunks,n))}finally{plain.fill(0)}
                    d.writeInt(n);d.write(sealed)
                    total+=n;chunks++
                    require(total<=MAX_OBJECT)
                }
                require(expected<0 || expected==total){"Source length changed"}
                guard()
                val e=Entry(id,name,mime.take(256),total,System.currentTimeMillis(),chunks)
                val meta=encodeMeta(e)
                val encrypted=try{seal(metaKey,meta,aad(bytes,2))}finally{meta.fill(0)}
                d.write(encrypted);d.writeInt(encrypted.size);d.write(endMagic)
                d.flush();file.fd.sync()
                e
            }
            // Re-read every encrypted chunk and tag, not just the index. A corrupted
            // staging object is never published even if its metadata still authenticates.
            guard()
            require(decrypt(part,master,id,null,guard)==entry)
            guard();moveNew(part,objectFile(dir,id))
            return entry
        }finally{buf.fill(0);dataKey.fill(0);metaKey.fill(0);part.delete()}
    }
    private fun layout(f:RandomAccessFile,master:ByteArray,id:UUID):Layout {
        require(f.length()>=HEADER+TRAILER+28)
        ensureMagic(f,objectMagic)
        val bytes=exact(f,16)
        require(MessageDigest.isEqual(bytes,idBytes(id))){"Object identity changed"}
        f.seek(f.length()-TRAILER)
        val size=f.readInt()
        require(size in 28..(MAX_META+28))
        ensureMagic(f,endMagic)
        val start=f.length()-TRAILER-size
        require(start>=HEADER)
        f.seek(start)
        val key=derive(master,bytes,"meta")
        val raw=try{open(key,exact(f,size),aad(bytes,2))}finally{key.fill(0)}
        val meta=try{decodeMeta(raw,id)}finally{raw.fill(0)}
        require(start==HEADER+meta.size+meta.chunks*OVERHEAD){"Object is truncated or malformed"}
        return Layout(meta,start)
    }
    fun readMeta(file:File,master:ByteArray,id:UUID):Entry=RandomAccessFile(file,"r").use{layout(it,master,id).entry}
    fun list(dir:File,master:ByteArray,guard:()->Unit={}):Directory {
        val rows=ArrayList<Entry>();var damaged=0
        val files=dir.listFiles()?:throw IOException("Vault unavailable")
        require(files.size<=MAX_FILES*2)
        for(file in files){
            guard()
            if(file.name.startsWith(".pending-"))continue // incomplete encrypted staging; never opened
            try{
                require(file.isFile && file.name.endsWith(".pv"))
                val id=UUID.fromString(file.name.removeSuffix(".pv"))
                require(file.name==id.toString()+".pv")
                rows.add(readMeta(file,master,id))
            }catch(_:Exception){damaged++}
        }
        return Directory(rows.sortedByDescending{it.created},damaged)
    }
    fun decrypt(file:File,master:ByteArray,id:UUID,output:OutputStream?,guard:()->Unit={}):Entry=RandomAccessFile(file,"r").use { f ->
        val layout=layout(f,master,id)
        val meta=layout.entry;val bytes=idBytes(id)
        val key=derive(master,bytes,"data")
        try{
            f.seek(HEADER);var total=0L
            for(seq in 0L until meta.chunks){
                guard()
                val expected=minOf(CHUNK.toLong(),meta.size-total).toInt()
                val n=f.readInt()
                require(n==expected && n>0)
                val raw=open(key,exact(f,n+28),aad(bytes,1,seq,n))
                try{require(raw.size==n);output?.write(raw)}finally{raw.fill(0)}
                total+=n
            }
            require(total==meta.size && f.filePointer==layout.dataEnd)
            guard();output?.flush();meta
        }finally{key.fill(0)}
    }
    private fun passKey(pass:CharArray,salt:ByteArray):ByteArray {
        require(pass.size in 12..1024){"Use a recovery passphrase of at least 12 characters"}
        val spec=PBEKeySpec(pass,salt,KDF_ITERATIONS,256)
        return try{SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded}
        finally{spec.clearPassword()}
    }
    private fun backupHeader(salt:ByteArray)=ByteBuffer.allocate(28).put(backupMagic).putInt(KDF_ITERATIONS).put(salt).array()
    private class MacOut(private val out:OutputStream,private val mac:Mac):OutputStream(){
        override fun write(b:Int){out.write(b);mac.update(b.toByte())}
        override fun write(b:ByteArray,off:Int,len:Int){out.write(b,off,len);mac.update(b,off,len)}
        override fun flush(){out.flush()}
    }
    private class MacIn(private val input:InputStream,private val mac:Mac):InputStream(){
        override fun read():Int=input.read().also{if(it>=0)mac.update(it.toByte())}
        override fun read(b:ByteArray,off:Int,len:Int):Int=input.read(b,off,len).also{if(it>0)mac.update(b,off,it)}
    }
    private fun mac(key:ByteArray)=Mac.getInstance("HmacSHA256").apply{init(SecretKeySpec(key,"HmacSHA256"))}
    /** Authenticated archive of existing ciphertext objects; no decrypted files leave the vault. */
    fun backup(dir:File,master:ByteArray,pass:CharArray,output:OutputStream,guard:()->Unit={}) {
        val listing=list(dir,master,guard)
        require(listing.damaged==0){"Damaged vault objects; backup not created"}
        require(listing.entries.size<=MAX_FILES)
        val salt=randomBytes(16);val header=backupHeader(salt)
        val key=passKey(pass,salt)
        val wrap=derive(key,salt,"backup-wrap");val auth=derive(key,salt,"backup-auth")
        key.fill(0)
        val buf=ByteArray(CHUNK)
        try{
            val m=mac(auth);val d=DataOutputStream(MacOut(output,m))
            d.write(header);d.write(seal(wrap,master,header));d.writeInt(listing.entries.size)
            for(entry in listing.entries){
                guard()
                val f=objectFile(dir,entry.id)
                // Never certify a corrupted object in a recovery backup.
                require(decrypt(f,master,entry.id,null,guard)==entry)
                val len=f.length()
                d.write(idBytes(entry.id));d.writeLong(len)
                FileInputStream(f).use { input ->
                    var n=0L
                    while(true){guard();val got=input.read(buf);if(got<0)break;d.write(buf,0,got);n+=got;require(n<=len)}
                    require(n==len)
                }
            }
            guard();d.flush();output.write(m.doFinal());output.flush()
        }finally{buf.fill(0);wrap.fill(0);auth.fill(0)}
    }
    /** Restore only to an empty private staging directory; authenticate complete archive before returning master. */
    fun recover(input:InputStream,pass:CharArray,stage:File,guard:()->Unit={}):ByteArray {
        require(stage.isDirectory && stage.listFiles()?.isEmpty()==true)
        val source=DataInputStream(input)
        val header=exact(source,28)
        val h=DataInputStream(ByteArrayInputStream(header))
        ensureMagic(h,backupMagic);require(h.readInt()==KDF_ITERATIONS){"Unsupported backup parameters"}
        val salt=exact(h,16)
        val key=passKey(pass,salt)
        val wrap=derive(key,salt,"backup-wrap");val auth=derive(key,salt,"backup-auth")
        key.fill(0)
        val buf=ByteArray(CHUNK)
        var root:ByteArray?=null;var success=false
        try{
            val m=mac(auth);m.update(header)
            val d=DataInputStream(MacIn(source,m))
            val master=open(wrap,exact(d,60),header);root=master;require(master.size==32)
            val count=d.readInt();require(count in 0..MAX_FILES)
            val seen=HashSet<UUID>()
            repeat(count){
                guard()
                val id=idFrom(exact(d,16));require(seen.add(id))
                val len=d.readLong();require(len in 64..(MAX_OBJECT+MAX_OBJECT/CHUNK*OVERHEAD+MAX_META+128))
                val dest=objectFile(stage,id);require(!dest.exists())
                FileOutputStream(dest).use { out ->
                    var rest=len
                    while(rest>0){guard();val n=minOf(rest,buf.size.toLong()).toInt();d.readFully(buf,0,n);out.write(buf,0,n);rest-=n}
                    out.fd.sync()
                }
            }
            val tag=exact(source,32);require(MessageDigest.isEqual(tag,m.doFinal()) && source.read()==-1){"Backup authentication failed"}
            // Also verify every individual object and all encrypted metadata.
            for(id in seen){guard();decrypt(objectFile(stage,id),master,id,null,guard)}
            guard();success=true;return master
        }finally{
            buf.fill(0);wrap.fill(0);auth.fill(0)
            if(!success){root?.fill(0);stage.listFiles()?.forEach{it.delete()}}
        }
    }
}

/** Session master exists only in RAM. Every operation checks liveness; closing destroys the held key. */
internal class VaultSession(private val root:ByteArray) : Closeable {
    @Volatile private var closed=false
    @Synchronized fun copyKey():ByteArray {check(!closed){"Vault locked"};return root.copyOf()}
    fun ensureOpen(){check(!closed){"Vault locked"}}
    @Synchronized override fun close(){closed=true;root.fill(0)}
}
