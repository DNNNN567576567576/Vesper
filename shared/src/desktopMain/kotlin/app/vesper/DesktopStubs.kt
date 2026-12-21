package app.vesper

import androidx.compose.runtime.Composable
import app.vesper.data.BackupException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.util.Properties

/** UI preferences in a properties file (M3 points it at %APPDATA%\Vesper). */
class PropertiesSettings(private val file: File) : Settings {
    private val props = Properties().apply { if (file.exists()) file.inputStream().use { load(it) } }

    override fun getString(key: String): String? = synchronized(props) { props.getProperty(key) }
    override fun putString(key: String, value: String) = synchronized(props) { props.setProperty(key, value); save() }
    override fun getBoolean(key: String, default: Boolean) = getString(key)?.toBooleanStrictOrNull() ?: default
    override fun putBoolean(key: String, value: Boolean) = putString(key, value.toString())

    private fun save() {
        file.parentFile?.mkdirs()
        file.outputStream().use { props.store(it, null) }
    }
}

// Backups are phone only: canBackup = false hides the buttons, so the rest is never called.
object DesktopVault : Vault {
    override val canBackup = false
    override val lastBackupAt: StateFlow<Long?> = MutableStateFlow(null)

    @Composable
    override fun rememberSavePicker(onPick: (String) -> Unit): (String) -> Unit = {}

    @Composable
    override fun rememberOpenPicker(onPick: (String) -> Unit): () -> Unit = {}

    override suspend fun write(target: String) = throw BackupException("backups are phone only for now.")
    override suspend fun restore(source: String) = throw BackupException("backups are phone only for now.")
    override fun restart() {}
}
