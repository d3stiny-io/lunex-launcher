package pro.d3stiny.lunex

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import pro.d3stiny.lunex.ui.LunexApp
import pro.d3stiny.lunex.ui.LunexTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppPaths.init(this)
        AppPaths.migrateSettings(this)
        DownloadManager.init(AppPaths.files)
        InstanceManager.init(AppPaths.files)
        SelectionStore.init(this)
        RuntimeManager.init(this)
        RuntimeManager.autoInstallIfMissing()
        enableEdgeToEdge()
        setContent {
            LunexTheme {
                LunexApp()
            }
        }
    }
}
