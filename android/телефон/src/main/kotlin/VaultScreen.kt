package work.maister.polka.local

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.IOException
import java.util.UUID

private object VaultWindowProtection {
    // Main-thread only; delayed release prevents an old sensitive frame appearing
    // in a screenshot during the route transition, including rapid reopen.
    private data class State(var count:Int,val original:Boolean)
    private val windows=java.util.WeakHashMap<android.view.Window,State>()
    fun enter(activity:android.app.Activity){
        val w=activity.window
        val state=windows.getOrPut(w){State(0,(w.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE)!=0)}
        state.count++;w.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    fun leave(activity:android.app.Activity){
        val w=activity.window;val state=windows[w]?:return
        state.count=(state.count-1).coerceAtLeast(0)
        if(state.count==0)w.decorView.postOnAnimation{
            w.decorView.postOnAnimation{
                if(windows[w]===state&&state.count==0){
                    if(!state.original)w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    windows.remove(w)
                }
            }
        }
    }
}
private data class VaultPass(val uri:Uri,val restore:Boolean)
private data class SourceInfo(val name:String,val mime:String,val size:Long)
private fun sourceInfo(context:Context,uri:Uri):SourceInfo {
    var name="Файл";var size=-1L
    context.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE),null,null,null)?.use{c->
        if(c.moveToFirst()){
            if(!c.isNull(0))name=c.getString(0)
            if(!c.isNull(1))size=c.getLong(1)
        }
    }
    return SourceInfo(name,context.contentResolver.getType(uri)?:"application/octet-stream",size)
}
private fun vaultSize(bytes:Long):String=when{
    bytes>=(1L shl 30)->"%.1f ГБ".format(bytes/(1L shl 30).toDouble())
    bytes>=(1L shl 20)->"%.1f МБ".format(bytes/(1L shl 20).toDouble())
    bytes>=1024->"%.1f КБ".format(bytes/1024.0)
    else->"$bytes Б"
}

/** Full-screen private vault. Its session never survives composition, backgrounding, or screen-off. */
@Composable
internal fun VaultScreen(onClose:()->Unit) {
    val context=LocalContext.current
    val activity=remember(context){context.vaultActivity()}
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val store=remember(activity){VaultStore(activity)}
    val scope=rememberCoroutineScope()
    var session by remember{mutableStateOf<VaultSession?>(null)}
    var directory by remember{mutableStateOf(VaultCrypto.Directory(emptyList(),0))}
    var status by remember{mutableStateOf("")}
    var protection by remember{mutableStateOf("")}
    var hasVault by remember{mutableStateOf(store.exists)}
    var busy by remember{mutableStateOf(false)}
    var job by remember{mutableStateOf<Job?>(null)}
    var generation by remember{mutableIntStateOf(0)}
    var used by remember{mutableLongStateOf(SystemClock.elapsedRealtime())}
    var exportId by remember{mutableStateOf<UUID?>(null)}
    var confirmExport by remember{mutableStateOf<VaultCrypto.Entry?>(null)}
    var confirmDelete by remember{mutableStateOf<VaultCrypto.Entry?>(null)}
    var passRequest by remember{mutableStateOf<VaultPass?>(null)}
    var pass by remember{mutableStateOf("")}
    var confirmPass by remember{mutableStateOf("")}
    fun touch(){used=SystemClock.elapsedRealtime()}
    fun lock(){
        generation++;job?.cancel();job=null;busy=false
        session?.close();session=null
        directory=VaultCrypto.Directory(emptyList(),0);protection=""
        confirmExport=null;confirmDelete=null
        passRequest=null;pass="";confirmPass=""
        status="Хранилище закрыто"
    }
    fun task(message:String,body:suspend CoroutineScope.()->Unit){
        if(job?.isActive==true)return
        val token=++generation
        busy=true;status=message;touch()
        job=scope.launch{
            try{body()}
            catch(e:CancellationException){if(generation==token)status="Операция прервана";throw e}
            catch(e:Exception){if(generation==token)status=when(e){
                is javax.crypto.AEADBadTagException->"Ключ, фраза или данные не прошли проверку"
                is android.security.keystore.KeyPermanentlyInvalidatedException->"Ключ Android недействителен. Данные не изменены."
                is android.security.keystore.UserNotAuthenticatedException->"Требуется повторная аутентификация Android"
                else->e.message?.take(220)?:"Операция не выполнена"
            }}
            finally{
                if(generation==token){busy=false;job=null;hasVault=store.exists;touch()}
            }
        }
    }
    suspend fun accept(s:VaultSession):VaultSession {
        var retained=false
        try{
            // A biometric/device-credential system activity may briefly pause this activity.
            // Never retain an unlocked key in an activity that did not return to foreground.
            withTimeout(5000){lifecycle.currentStateFlow.first{it.isAtLeast(Lifecycle.State.RESUMED)}}
            currentCoroutineContext().ensureActive()
            session?.close();session=s;retained=true;touch()
            protection=withContext(Dispatchers.IO){store.protection()}
            return s
        }finally{if(!retained)s.close()}
    }
    suspend fun acquire():VaultSession {
        session?.let{it.ensureOpen();return it}
        withTimeout(5000){lifecycle.currentStateFlow.first{it.isAtLeast(Lifecycle.State.RESUMED)}}
        check(store.exists){"Сначала создайте хранилище"}
        return accept(store.unlock())
    }
    suspend fun <T> useKey(s:VaultSession,body:(ByteArray,()->Unit)->T):T=withContext(Dispatchers.IO){
        val ctx=currentCoroutineContext()
        val guard={ctx.ensureActive();s.ensureOpen()}
        guard()
        val master=s.copyKey()
        try{body(master,guard)}finally{master.fill(0)}
    }
    suspend fun reload(s:VaultSession){
        val result=useKey(s){master,guard->VaultCrypto.list(store.objects,master,guard)}
        if(session===s){directory=result;hasVault=true}
    }
    val importer=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->
        if(uris.isNotEmpty())task("Импорт файлов…"){
            val s=acquire()
            var count=0
            try{
                for(uri in uris){
                    useKey(s){key,guard->
                        val info=sourceInfo(context,uri)
                        val source=context.contentResolver.openInputStream(uri)?:throw IOException("Источник недоступен")
                        source.use{VaultCrypto.import(store.objects,key,it,info.name,info.mime,info.size,guard)}
                        store.syncObjects()
                    };count++
                }
                status="Сохранено: $count · оригиналы не изменены"
            }finally{if(session===s&&currentCoroutineContext().isActive)reload(s)}
        }
    }
    val exporter=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){uri->
        val id=exportId;exportId=null
        if(uri!=null&&id!=null)task("Проверка и экспорт…"){
            val s=acquire()
            useKey(s){key,guard->
                val f=VaultCrypto.objectFile(store.objects,id)
                // Check the entire object's tags and structure before opening the explicit plaintext destination.
                VaultCrypto.decrypt(f,key,id,null,guard)
                guard()
                val out=context.contentResolver.openOutputStream(uri,"wt")?:throw IOException("Не удалось открыть место экспорта")
                out.use{VaultCrypto.decrypt(f,key,id,it,guard)}
            }
            reload(s);status="Незашифрованная копия экспортирована"
        }
    }
    val backupPicker=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){uri->
        if(uri!=null){pass="";confirmPass="";passRequest=VaultPass(uri,false)}
    }
    val restorePicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null){pass="";confirmPass="";passRequest=VaultPass(uri,true)}
    }
    DisposableEffect(activity,lifecycle){
        VaultWindowProtection.enter(activity)
        val observer=LifecycleEventObserver{_,event->
            if(event==Lifecycle.Event.ON_STOP && !store.prompting)lock()
        }
        lifecycle.addObserver(observer)
        val receiver=object:BroadcastReceiver(){override fun onReceive(c:Context?,i:Intent?){if(i?.action==Intent.ACTION_SCREEN_OFF)lock()}}
        ContextCompat.registerReceiver(activity,receiver,IntentFilter(Intent.ACTION_SCREEN_OFF),ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose{
            lifecycle.removeObserver(observer);runCatching{activity.unregisterReceiver(receiver)}
            lock()
            VaultWindowProtection.leave(activity)
        }
    }
    LaunchedEffect(session){
        while(session!=null){
            delay(1000)
            if(!busy&&SystemClock.elapsedRealtime()-used>=120_000L)lock()
        }
    }
    BackHandler{lock();onClose()}
    Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background){
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal=20.dp,vertical=12.dp)
            .pointerInput(Unit){awaitPointerEventScope{while(true){awaitPointerEvent();touch()}}},
            verticalArrangement=Arrangement.spacedBy(12.dp)){
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                TextButton(onClick={lock();onClose()}){Text("Назад")}
                if(session!=null)TextButton(onClick={lock()}){Text("Закрыть")}
            }
            Text("Хранилище",style=MaterialTheme.typography.headlineLarge)
            if(session==null){
                Text(if(hasVault)"Зашифрованные файлы закрыты." else "Личное зашифрованное хранилище на этом устройстве.")
                Text("PIN, пароль или сильная биометрия Android. Ключ и файлы не отправляются в облако.",style=MaterialTheme.typography.bodyMedium)
                Button(enabled=!busy,onClick={
                    task(if(hasVault)"Аутентификация…" else "Создание хранилища…"){
                        val s=accept(if(store.exists)store.unlock() else store.create())
                        reload(s);status=""
                    }
                }){Text(if(hasVault)"Открыть хранилище" else "Создать хранилище")}
                if(!hasVault)OutlinedButton(enabled=!busy,onClick={restorePicker.launch(arrayOf("*/*"))}){Text("Восстановить из резервной копии")}
                if(!store.canAuthenticate())Text("Настройте защищённую блокировку экрана в Android.",color=MaterialTheme.colorScheme.error)
            }else{
                Text("Открыто · $protection",style=MaterialTheme.typography.bodySmall)
                if(directory.damaged>0)Text("Повреждённых объектов: ${directory.damaged}. Они сохранены без изменений.",color=MaterialTheme.colorScheme.error)
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    Button(enabled=!busy,onClick={importer.launch(arrayOf("*/*"))}){Text("Импорт")}
                    OutlinedButton(enabled=!busy,onClick={backupPicker.launch("Polka-vault.pvb")}){Text("Резервная копия")}
                }
                if(directory.entries.isEmpty())Text("Здесь пока нет файлов.")
                LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    items(directory.entries,key={it.id.toString()}){entry->
                        Card(Modifier.fillMaxWidth()){
                            Column(Modifier.padding(12.dp)){
                                Text(entry.name,maxLines=2,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleMedium)
                                Text(vaultSize(entry.size),style=MaterialTheme.typography.bodySmall)
                                Row{
                                    TextButton(enabled=!busy,onClick={task("Проверка целостности…"){
                                        val s=acquire()
                                        useKey(s){key,guard->VaultCrypto.decrypt(VaultCrypto.objectFile(store.objects,entry.id),key,entry.id,null,guard)}
                                        status="Целостность подтверждена"
                                    }}){Text("Проверить")}
                                    TextButton(enabled=!busy,onClick={confirmExport=entry}){Text("Экспорт")}
                                    TextButton(enabled=!busy,onClick={confirmDelete=entry}){Text("Удалить копию")}
                                }
                            }
                        }
                    }
                }
            }
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(status.isNotBlank())Text(status,style=MaterialTheme.typography.bodySmall)
        }
    }
    confirmExport?.let{entry->
        AlertDialog(onDismissRequest={confirmExport=null},title={Text("Экспортировать файл?")},
            text={Text("Будет создана незашифрованная копия за пределами хранилища. Зашифрованный файл останется здесь.")},
            confirmButton={TextButton(onClick={confirmExport=null;exportId=entry.id;exporter.launch(entry.name)}){Text("Экспортировать")}},
            dismissButton={TextButton(onClick={confirmExport=null}){Text("Отмена")}})
    }
    confirmDelete?.let{entry->
        AlertDialog(onDismissRequest={confirmDelete=null},title={Text("Удалить копию из хранилища?")},
            text={Text("Зашифрованная копия будет удалена без корзины. Исходный файл вне хранилища не изменяется.")},
            confirmButton={TextButton(onClick={
                confirmDelete=null;task("Удаление копии…"){
                    val s=acquire()
                    useKey(s){key,guard->
                        val f=VaultCrypto.objectFile(store.objects,entry.id)
                        check(VaultCrypto.readMeta(f,key,entry.id)==entry){"Файл изменён"}
                        guard();check(f.delete()){"Не удалось удалить копию"};store.syncObjects()
                    }
                    reload(s);status="Копия удалена из хранилища"
                }
            }){Text("Удалить")}},dismissButton={TextButton(onClick={confirmDelete=null}){Text("Отмена")}})
    }
    passRequest?.let{request->
        AlertDialog(onDismissRequest={passRequest=null;pass="";confirmPass=""},title={Text(if(request.restore)"Фраза восстановления" else "Защита резервной копии")},
            text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text(if(request.restore)"Введите прежнюю фразу. Восстановление доступно только в пустое хранилище." else "Выберите длинную уникальную фразу (лучше 5–6 случайных слов). Без неё резервную копию восстановить нельзя.")
                OutlinedTextField(pass,{pass=it.take(1024);touch()},label={Text("Фраза")},singleLine=true,visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password))
                if(!request.restore)OutlinedTextField(confirmPass,{confirmPass=it.take(1024);touch()},label={Text("Повторите")},singleLine=true,visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password))
            }},
            confirmButton={TextButton(enabled=pass.length>=12&&(request.restore||pass==confirmPass),onClick={
                val secret=pass.toCharArray();pass="";confirmPass="";passRequest=null
                task(if(request.restore)"Проверка резервной копии…" else "Шифрование резервной копии…"){
                    try{
                        if(request.restore){
                            val input=withContext(Dispatchers.IO){context.contentResolver.openInputStream(request.uri)?:throw IOException("Копия недоступна")}
                            val ctx=currentCoroutineContext()
                            val restored=input.use{store.restore(it,secret){ctx.ensureActive()}}
                            val s=accept(restored);reload(s);status="Хранилище восстановлено"
                        }else{
                            val s=acquire()
                            useKey(s){key,guard->
                                val out=context.contentResolver.openOutputStream(request.uri,"wt")?:throw IOException("Место сохранения недоступно")
                                out.use{VaultCrypto.backup(store.objects,key,secret,it,guard)}
                            }
                            reload(s);status="Зашифрованная резервная копия сохранена"
                        }
                    }finally{secret.fill('\u0000')}
                }
            }){Text(if(request.restore)"Восстановить" else "Сохранить")}},
            dismissButton={TextButton(onClick={passRequest=null;pass="";confirmPass=""}){Text("Отмена")}})
    }
}
