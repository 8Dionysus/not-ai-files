package work.maister.polka.local

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import android.system.Os
import android.system.OsConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal fun Context.vaultActivity():Activity=when(this){
    is Activity->this
    is ContextWrapper->baseContext.vaultActivity()
    else->error("Vault requires an activity")
}

/** Keystore authentication is cryptographically bound to the one wrapping/unwrapping operation. */
internal class VaultStore(private val activity:Activity) {
    companion object {
        private const val ALIAS="work.maister.polka.local.private-vault.wrap.v1"
        private const val KEY_AUTH=KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL
        private const val AUTH=BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        private val magic="PVKEY001".toByteArray(Charsets.US_ASCII)
        private val aad=("work.maister.polka.local/vault/wrapped-master/v1").toByteArray(Charsets.UTF_8)
    }
    private val base=activity.noBackupFilesDir
    private val root=File(base,"private-vault-v1")
    val objects get()=File(root,"objects")
    val exists get()=root.exists()
    private val envelope get()=File(root,"master.wrap")
    fun canAuthenticate():Boolean=activity.getSystemService(BiometricManager::class.java).canAuthenticate(AUTH)==BiometricManager.BIOMETRIC_SUCCESS
    private fun keyStore()=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
    private fun generate(strongBox:Boolean):SecretKey=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").run {
        init(KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .setUserAuthenticationRequired(true)
            .setUserAuthenticationParameters(0,KEY_AUTH)
            .setIsStrongBoxBacked(strongBox)
            .build())
        generateKey()
    }
    private fun info(key:SecretKey):KeyInfo=SecretKeyFactory.getInstance(key.algorithm,"AndroidKeyStore").getKeySpec(key,KeyInfo::class.java) as KeyInfo
    private fun key(create:Boolean):SecretKey {
        val previous=keyStore().getKey(ALIAS,null)
        val result= when {
            previous is SecretKey->previous
            !create->throw IOException("Ключ хранилища утрачен. Данные не изменены.")
            previous!=null->throw IOException("Недопустимый ключ хранилища")
            activity.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)->
                try{generate(true)}catch(_:StrongBoxUnavailableException){generate(false)}
            else->generate(false)
        }
        val i=info(result)
        require(i.keySize==256 && (i.purposes and (KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT))==
            (KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT) &&
            i.blockModes.contentEquals(arrayOf(KeyProperties.BLOCK_MODE_GCM)) &&
            i.encryptionPaddings.contentEquals(arrayOf(KeyProperties.ENCRYPTION_PADDING_NONE)) &&
            i.isUserAuthenticationRequired && (i.userAuthenticationType and KEY_AUTH)==KEY_AUTH &&
            i.userAuthenticationValidityDurationSeconds<=0){"Ключ не обеспечивает обязательную аутентификацию"}
        return result
    }
    fun protection():String = runCatching {
        val i=info(key(false))
        when(i.securityLevel){
            KeyProperties.SECURITY_LEVEL_STRONGBOX->"StrongBox"
            KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT->"Аппаратный TEE"
            KeyProperties.SECURITY_LEVEL_SOFTWARE->"Программный Android Keystore"
            else->"Уровень Keystore не подтверждён"
        }
    }.getOrDefault("Ключ недоступен")
    @Volatile var prompting=false
        private set
    private suspend fun authenticate(cipher:Cipher,title:String):Cipher=withContext(Dispatchers.Main.immediate) {
        require(canAuthenticate()){"Настройте PIN, пароль или сильную биометрию Android"}
        prompting=true
        try{suspendCancellableCoroutine { cont ->
            val cancel=CancellationSignal()
            cont.invokeOnCancellation{cancel.cancel()}
            val prompt=BiometricPrompt.Builder(activity).setTitle(title)
                .setSubtitle("Доступ к зашифрованным файлам")
                .setAllowedAuthenticators(AUTH).setConfirmationRequired(true).build()
            prompt.authenticate(BiometricPrompt.CryptoObject(cipher),cancel,activity.mainExecutor,object:BiometricPrompt.AuthenticationCallback(){
                override fun onAuthenticationSucceeded(result:BiometricPrompt.AuthenticationResult){
                    if(!cont.isActive)return
                    val authenticated=result.cryptoObject?.cipher
                    if(authenticated==null)cont.resumeWithException(IOException("Криптографическая аутентификация не подтверждена"))
                    else cont.resume(authenticated)
                }
                override fun onAuthenticationError(code:Int,errString:CharSequence){
                    if(cont.isActive)cont.resumeWithException(IOException("Аутентификация отменена или недоступна"))
                }
            })
        }}finally{prompting=false}
    }
    private fun fsync(dir:File){
        val fd=Os.open(dir.absolutePath,OsConstants.O_RDONLY,0)
        try{Os.fsync(fd)}finally{Os.close(fd)}
    }
    fun syncObjects(){fsync(objects)}
    private fun stage():File=File(base,".vault-stage-"+UUID.randomUUID()).also{check(it.mkdir());check(File(it,"objects").mkdir())}
    private fun checkEmpty(){check(!root.exists()){"Хранилище уже существует; восстановление не перезаписывает его"}}
    private fun readEnvelope():ByteArray {
        require(root.isDirectory && objects.isDirectory && envelope.isFile && envelope.length()==68L){"Повреждённое хранилище. Данные не изменены."}
        return envelope.readBytes().also{require(it.size==68 && it.copyOfRange(0,8).contentEquals(magic))}
    }
    suspend fun unlock():VaultSession {
        require(canAuthenticate()){"Настройте защищённую блокировку Android"}
        val data=withContext(Dispatchers.IO){readEnvelope()}
        val c=withContext(Dispatchers.IO){Cipher.getInstance("AES/GCM/NoPadding").apply{
            init(Cipher.DECRYPT_MODE,key(false),GCMParameterSpec(128,data,8,12))
        }}
        val authenticated=authenticate(c,"Открыть хранилище")
        val master=authenticated.run{updateAAD(aad);doFinal(data,20,48)}
        if(master.size!=32){master.fill(0);throw IOException("Недопустимый ключ")}
        return VaultSession(master)
    }
    suspend fun create():VaultSession {
        require(canAuthenticate()){"Настройте защищённую блокировку Android"}
        withContext(Dispatchers.IO){checkEmpty()}
        val stage=withContext(Dispatchers.IO){stage()}
        val master=VaultCrypto.randomBytes(32)
        var success=false
        try{
            wrapAndCommit(stage,master,"Создать хранилище")
            success=true;return VaultSession(master)
        }finally{if(!success){master.fill(0);withContext(NonCancellable+Dispatchers.IO){stage.deleteRecursively()}}}
    }
    suspend fun restore(input:InputStream,pass:CharArray,guard:()->Unit={}):VaultSession {
        require(canAuthenticate()){"Настройте защищённую блокировку Android"}
        withContext(Dispatchers.IO){checkEmpty()}
        val stage=withContext(Dispatchers.IO){stage()}
        var master:ByteArray?=null
        var success=false
        try{
            withContext(Dispatchers.IO){master=input.use{VaultCrypto.recover(it,pass,File(stage,"objects"),guard)}}
            val recovered=master?:throw IOException("Ключ восстановления недоступен")
            wrapAndCommit(stage,recovered,"Подтвердить восстановление")
            success=true;return VaultSession(recovered)
        }finally{pass.fill('\u0000');if(!success){master?.fill(0);withContext(NonCancellable+Dispatchers.IO){stage.deleteRecursively()}}}
    }
    private suspend fun wrapAndCommit(stage:File,master:ByteArray,title:String){
        val c=withContext(Dispatchers.IO){checkEmpty();Cipher.getInstance("AES/GCM/NoPadding").apply{init(Cipher.ENCRYPT_MODE,key(true))}}
        val authenticated=authenticate(c,title)
        withContext(Dispatchers.IO){
            checkEmpty()
            authenticated.updateAAD(aad)
            val encrypted=authenticated.doFinal(master)
            val nonce=authenticated.iv
            require(nonce.size==12 && encrypted.size==48)
            val target=File(stage,"master.wrap")
            FileOutputStream(target).use{it.write(magic);it.write(nonce);it.write(encrypted);it.fd.sync()}
            fsync(File(stage,"objects"));fsync(stage)
            // Atomic directory publication: a failed restore never replaces a preexisting vault.
            checkEmpty();Files.move(stage.toPath(),root.toPath(),StandardCopyOption.ATOMIC_MOVE)
            fsync(base)
        }
    }
}
