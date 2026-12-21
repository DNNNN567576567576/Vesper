package app.vesper.data

// Test-only stand-ins for row writes the app no longer makes (notes, tasks, groups and lobe deletes). They go through
// SyncDao, so Room and the sync triggers see the same statements a DAO call would make.

suspend fun AppDatabase.note(id: Long): Note? = syncDao().notes().firstOrNull { it.id == id }

suspend fun AppDatabase.editNote(id: Long, title: String, content: String, at: Long) =
    syncDao().update(note(id)!!.copy(title = title, content = content, updatedAt = at))

/** A note and its pages. */
suspend fun AppDatabase.deleteNote(id: Long) =
    syncDao().notes().filter { it.id == id || it.parentId == id }.forEach { syncDao().deleteNote(it.uid) }

suspend fun AppDatabase.litTasks(): List<Task> = syncDao().tasks().filter { it.snuffedAt == null }.sortedBy { it.id }
suspend fun AppDatabase.snuffedTasks(): List<Task> = syncDao().tasks().filter { it.snuffedAt != null }.sortedByDescending { it.snuffedAt }

suspend fun AppDatabase.snuffTask(id: Long, at: Long?) =
    syncDao().update(syncDao().tasks().single { it.id == id }.copy(snuffedAt = at))

suspend fun AppDatabase.deleteLobe(id: Long) = syncDao().deleteLobe(syncDao().lobes().single { it.id == id }.uid)
suspend fun AppDatabase.deleteBranch(id: Long) = syncDao().deleteBranch(syncDao().branches().single { it.id == id }.uid)

/** A group moving to another lobe, its ideas with it. */
suspend fun AppDatabase.moveBranch(id: Long, lobeId: Long, at: Long) {
    syncDao().update(syncDao().branches().single { it.id == id }.copy(lobeId = lobeId))
    syncDao().ideas().filter { it.branchId == id }.forEach { syncDao().update(it.copy(lobeId = lobeId, updatedAt = at)) }
}
