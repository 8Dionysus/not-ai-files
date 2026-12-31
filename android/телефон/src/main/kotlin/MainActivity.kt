package work.maister.polka.local

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache

class App : Application(), SingletonImageLoader.Factory {
    override fun newImageLoader(context: coil3.PlatformContext) = ImageLoader.Builder(context)
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, .15).build() }.build()
}
class MainActivity : ComponentActivity() {
    private val b: Browser by viewModels()
    private var allowed by mutableStateOf(false)
    override fun onResume() { super.onResume(); allowed = Environment.isExternalStorageManager() }
    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved); enableEdgeToEdge()
        allowed = Environment.isExternalStorageManager()
        if (saved == null) take(intent)
        setContent { Look {
            var vaultOpen by remember { mutableStateOf(false) }
            val savedFiles = rememberSaveableStateHolder()
            if (vaultOpen) VaultScreen(onClose = { vaultOpen = false })
            else if (allowed) savedFiles.SaveableStateProvider("files") {
                Screen(b, onVaultOpen = { vaultOpen = true })
            } else {
                val t = LocalTones.current
                Surface(color = t.ground, modifier = Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().padding(28.dp).systemBarsPadding(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.Start) {
                        Icon(Icons.folder, null, Modifier.size(49.dp), tint = t.accent)
                        Spacer(Modifier.height(20.dp))
                        Text(androidx.compose.ui.res.stringResource(R.string.app_name), fontSize = 32.sp)
                        Spacer(Modifier.height(10.dp))
                        Text("Откройте доступ к общим файлам телефона, чтобы просматривать, искать и перемещать их без сети. Закрытые каталоги других приложений недоступны.", color = t.soft)
                        Spacer(Modifier.height(22.dp))
                        Button(onClick = { startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))) }) { Text("Доступ к файлам") }
                        TextButton(onClick = { vaultOpen = true }) { Text("Личное хранилище") }
                    }
                }
            }
        } }
    }
    fun showInstaller(addr:String) {
        lifecycleScope.launch {
            try {
                val intent=withContext(Dispatchers.IO){installerIntent(this@MainActivity,addr)}
                startActivity(intent)
            } catch (e:CancellationException){throw e} catch (_:Exception){b.tell("Системный установщик недоступен")}
        }
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); take(i) }
    private fun take(i: Intent) {
        when (i.action) {
            Intent.ACTION_SEND -> i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)?.let { b.overview();b.incoming = listOf(it) }
            Intent.ACTION_SEND_MULTIPLE -> i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)?.let { b.overview();b.incoming = it }
        }
    }
}
