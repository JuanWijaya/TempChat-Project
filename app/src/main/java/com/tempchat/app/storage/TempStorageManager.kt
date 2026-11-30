package com.tempchat.app.storage

import java.io.File

/**
 * Outcome of removing temporary session files managed by TempChat.
 */
sealed interface CleanupResult {
    data object Success : CleanupResult

    data class PartialFailure(val failedCount: Int) : CleanupResult
}

/**
 * Contract for clearing temporary session storage so session lifecycle logic remains testable.
 */
interface TempStorageCleaner {
    fun cleanupSessionData(): CleanupResult
}

/**
 * Owns TempChat's private temporary directories and ensures leftover session files are removed
 * without touching anything exported by the user outside app-private storage.
 */
class TempStorageManager(
    private val privateFilesDir: File,
    private val privateCacheDir: File,
) : TempStorageCleaner {

    fun sessionFilesRoot(): File = File(privateFilesDir, SESSION_DIR_NAME)

    fun sessionCacheRoot(): File = File(privateCacheDir, SESSION_DIR_NAME)

    override fun cleanupSessionData(): CleanupResult {
        var failedDeletes = 0
        val targets = listOf(sessionFilesRoot(), sessionCacheRoot())
        for (target in targets) {
            if (target.exists()) {
                failedDeletes += deleteRecursivelyCountingFailures(target)
            }
        }
        return if (failedDeletes == 0) {
            CleanupResult.Success
        } else {
            CleanupResult.PartialFailure(failedDeletes)
        }
    }

    private fun deleteRecursivelyCountingFailures(file: File): Int {
        var failures = 0
        if (file.isDirectory) {
            val children = file.listFiles()
            if (children == null) {
                return 1
            }
            for (child in children) {
                failures += deleteRecursivelyCountingFailures(child)
            }
        }
        if (file.exists() && !file.delete()) {
            failures += 1
        }
        return failures
    }

    companion object {
        private const val SESSION_DIR_NAME = "temp_session"
    }
}
