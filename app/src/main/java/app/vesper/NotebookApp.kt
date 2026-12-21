package app.vesper

import android.app.Application
import android.util.Log
import android.widget.Toast
import androidx.room.Room
import app.vesper.data.AppDatabase
import app.vesper.data.ALL_MIGRATIONS
import app.vesper.data.SYNC_TRIGGERS_CALLBACK
import app.vesper.sync.SyncManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.io.File

class NotebookApp : Application(), VesperHost {
    override fun onCreate() {
        super.onCreate()
        AlarmKeys.ensureChannel(this)
        appScope.launch { try { alarms.rescheduleAll(afterGap = false) } catch (e: Exception) { Log.e("Vesper", "alarm reschedule", e) } }
        DailyOrder.load(settings) // before the widget first reads the Daily items
        // The home-screen Daily widget follows the Daily items: ticks here, sync, the midnight reset.
        appScope.launch {
            try {
                val dao = db.brainDao()
                combine(dao.observeLobes(), dao.observeIdeas(), DailyOrder.uids) { l, i, o -> dailyItems(l, i, o).map { Triple(it.id, it.title, it.done) } }
                    .distinctUntilChanged().collect { DailyWidget.refresh(this@NotebookApp) }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.e("Vesper", "daily widget watch", e) }
        }
    }

    override val db: AppDatabase by lazy {
        Room.databaseBuilder(this, AppDatabase::class.java, DB_NAME)
            .addMigrations(*ALL_MIGRATIONS)
            .addCallback(SYNC_TRIGGERS_CALLBACK)
            .build()
    }

    /** Epoch millis of the last successful [app.vesper.data.writeBackup]; null = never. */
    val lastBackupAt: MutableStateFlow<Long?> by lazy {
        MutableStateFlow(getSharedPreferences(PREFS, MODE_PRIVATE).getLong(KEY_LAST_BACKUP, 0L).takeIf { it > 0 })
    }

    override val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val settings: Settings by lazy {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        object : Settings {
            override fun getString(key: String) = prefs.getString(key, null)
            override fun putString(key: String, value: String) = prefs.edit().putString(key, value).apply()
            override fun getBoolean(key: String, default: Boolean) = prefs.getBoolean(key, default)
            override fun putBoolean(key: String, value: Boolean) = prefs.edit().putBoolean(key, value).apply()
        }
    }
    override val vault: Vault by lazy { AndroidVault(this) }
    override val alarms by lazy { AndroidAlarmScheduler(this) }

    /** Set by MainActivity while it is open: shows the Android 13+ notification permission dialog. */
    var askNotifications: (() -> Unit)? = null
    override val sync by lazy { SyncManager(db, appScope, AndroidSyncPlatform(this), ::reportError) }

    override fun shareNote(png: ByteArray, name: String) {
        try {
            val dir = File(cacheDir, "share").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
            val file = File(dir, name.replace(Regex("[^\\p{L}\\p{N}]+"), "-").trim('-').take(40).ifEmpty { "note" } + ".png").also { it.writeBytes(png) }
            val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.share", file)
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("image/png")
                .putExtra(android.content.Intent.EXTRA_STREAM, uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = android.content.ClipData.newRawUri("", uri)
            startActivity(android.content.Intent.createChooser(send, null).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) { reportError("share the note", e) }
    }

    override fun reportError(what: String, e: Throwable) {
        Log.e("Vesper", what, e)
        appScope.launch(Dispatchers.Main) {
            Toast.makeText(this@NotebookApp, "Could not $what", Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        const val DB_NAME = "pixel-notebook.db"
        const val PREFS = "vesper"
        const val KEY_LAST_BACKUP = "lastBackupAt"
    }
}
