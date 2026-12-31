package work.maister.polka.local

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import java.io.*
import java.util.UUID

/** Debug-only synthetic entrypoint, never included in release. */
class VaultQaActivity:ComponentActivity(){
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        setContent{Look{VaultScreen{finish()}}}
    }
}

class VaultQaInstrumentation:Instrumentation(){
    override fun onCreate(arguments:Bundle?){super.onCreate(arguments);start()}
    override fun onStart(){
        val temp=File(targetContext.cacheDir,"vault-qa-"+UUID.randomUUID())
        val result=Bundle()
        try{
            check(temp.mkdir())
            val objects=File(temp,"objects").also{check(it.mkdir())}
            val master=VaultCrypto.randomBytes(32)
            val secret="distinct-secret-name-2026.txt"
            val data=ByteArray(VaultCrypto.CHUNK*2+123){(it*31).toByte()}
            val first=VaultCrypto.import(objects,master,ByteArrayInputStream(data),secret,"text/plain",data.size.toLong())
            val empty=VaultCrypto.import(objects,master,ByteArrayInputStream(ByteArray(0)),"empty","application/octet-stream",0)
            val f=VaultCrypto.objectFile(objects,first.id)
            val original=f.readBytes()
            check(!original.toString(Charsets.ISO_8859_1).contains(secret))
            check(VaultCrypto.list(objects,master).entries.size==2)
            val out=ByteArrayOutputStream();check(VaultCrypto.decrypt(f,master,first.id,out)==first);check(out.toByteArray().contentEquals(data))
            check(VaultCrypto.decrypt(VaultCrypto.objectFile(objects,empty.id),master,empty.id,null).size==0L)
            fun reject(block:()->Unit){var rejected=false;try{block()}catch(_:Exception){rejected=true};check(rejected)}
            // Ciphertext bitflip, truncation, trailing data, reordered authenticated chunks, cross-object identity.
            val damaged=original.copyOf();damaged[100]=(damaged[100].toInt() xor 1).toByte()
            f.writeBytes(damaged);reject{VaultCrypto.decrypt(f,master,first.id,null)}
            f.writeBytes(original.copyOf(original.size-1));reject{VaultCrypto.readMeta(f,master,first.id)}
            f.writeBytes(original+byteArrayOf(0));reject{VaultCrypto.readMeta(f,master,first.id)}
            val swapped=original.copyOf();val n=VaultCrypto.CHUNK+32
            original.copyInto(swapped,24,24+n,24+2*n);original.copyInto(swapped,24+n,24,24+n)
            f.writeBytes(swapped);reject{VaultCrypto.decrypt(f,master,first.id,null)}
            f.writeBytes(original);reject{VaultCrypto.readMeta(f,master,empty.id)}
            val other=VaultCrypto.randomBytes(32);reject{VaultCrypto.readMeta(f,other,first.id)};other.fill(0)
            val count=objects.listFiles()!!.size
            reject{VaultCrypto.import(objects,master,ByteArrayInputStream(data),"changed","text/plain",data.size.toLong()+1)}
            check(objects.listFiles()!!.size==count)
            reject{VaultCrypto.import(objects,master,ByteArrayInputStream(data),"cancelled","text/plain",data.size.toLong()){throw IOException("cancel")}}
            check(objects.listFiles()!!.size==count)
            // Inject corruption after the encrypted stage is fully written but before publication.
            var injected=false
            reject{VaultCrypto.import(objects,master,ByteArrayInputStream(data),"corrupt-stage","text/plain",data.size.toLong()){
                if(!injected){
                    val pending=objects.listFiles()!!.firstOrNull{it.name.startsWith(".pending-")&&it.length()>data.size}
                    if(pending!=null)RandomAccessFile(pending,"rw").use{raf->
                        raf.seek(raf.length()-8);val footer=ByteArray(8);raf.readFully(footer)
                        if(footer.contentEquals("PVEND001".toByteArray())){
                            raf.seek(100);val old=raf.readByte();raf.seek(100);raf.writeByte(old.toInt() xor 1);injected=true
                        }
                    }
                }
            }}
            check(injected&&objects.listFiles()!!.size==count)
            // Portable encrypted backup + fresh staged recovery; wrong passphrase and damaged archives leave stage empty.
            val phrase="seven river amber lantern mountain".toCharArray()
            val archive=ByteArrayOutputStream();VaultCrypto.backup(objects,master,phrase,archive)
            val payload=archive.toByteArray()
            check(!payload.toString(Charsets.ISO_8859_1).contains(secret))
            val recoveredDir=File(temp,"recovered").also{check(it.mkdir())}
            val recovered=VaultCrypto.recover(ByteArrayInputStream(payload),phrase,recoveredDir)
            check(recovered.contentEquals(master))
            val recoveredOut=ByteArrayOutputStream()
            VaultCrypto.decrypt(VaultCrypto.objectFile(recoveredDir,first.id),recovered,first.id,recoveredOut)
            check(recoveredOut.toByteArray().contentEquals(data))
            val wrong=File(temp,"wrong").also{check(it.mkdir())}
            reject{VaultCrypto.recover(ByteArrayInputStream(payload),"wrong password here".toCharArray(),wrong)}
            check(wrong.listFiles()!!.isEmpty())
            reject{VaultCrypto.recover(ByteArrayInputStream(payload.copyOf(payload.size-1)),phrase,wrong)}
            check(wrong.listFiles()!!.isEmpty())
            val altered=payload.copyOf();altered[altered.size/2]=(altered[altered.size/2].toInt() xor 1).toByte()
            reject{VaultCrypto.recover(ByteArrayInputStream(altered),phrase,wrong)}
            check(wrong.listFiles()!!.isEmpty())
            reject{VaultCrypto.recover(ByteArrayInputStream(payload+byteArrayOf(7)),phrase,wrong)}
            check(wrong.listFiles()!!.isEmpty())
            check(f.readBytes().contentEquals(original))
            val session=VaultSession(master.copyOf());session.close();reject{session.copyKey()}
            phrase.fill('\u0000');recovered.fill(0);master.fill(0)
            result.putString("stream","PASS: exact multi-chunk/empty roundtrip; encrypted names; bitflip/truncate/append/reorder/cross-ID/wrong-key rejected; cancelled/length-changed/corrupted-stage import atomic; portable backup/recovery/wrong-pass/tampered archive/trailing bytes rejected; session key wiped")
            finish(Activity.RESULT_OK,result)
        }catch(e:Throwable){result.putString("stream","FAIL: "+e.stackTraceToString());finish(Activity.RESULT_CANCELED,result)}
        finally{temp.deleteRecursively()}
    }
}
