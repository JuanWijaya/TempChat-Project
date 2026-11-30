package com.tempchat.app

import com.tempchat.app.session.CleanupStatus
import com.tempchat.app.session.ConnectionStatus
import com.tempchat.app.session.SessionManager
import com.tempchat.app.session.SessionRole
import com.tempchat.app.storage.CleanupResult
import com.tempchat.app.storage.TempStorageCleaner
import com.tempchat.app.storage.TempStorageManager
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionFoundationTest {

    @Test
    fun tempStorageManagerRemovesOnlyTempSessionDirectories() {
        val sandbox = Files.createTempDirectory("tempchat_test").toFile()
        try {
            val filesDir = File(sandbox, "files").apply { mkdirs() }
            val cacheDir = File(sandbox, "cache").apply { mkdirs() }
            val exportedFile = File(filesDir, "user_unrelated.txt").apply { writeText("keep") }

            val manager = TempStorageManager(privateFilesDir = filesDir, privateCacheDir = cacheDir)
            manager.sessionFilesRoot().mkdirs()
            manager.sessionCacheRoot().mkdirs()
            val tempMsgFile = File(manager.sessionFilesRoot(), "vn_1.m4a").apply { writeText("temp") }
            val tempChunkFile = File(manager.sessionCacheRoot(), "chunk_0.bin").apply { writeText("chunk") }

            val result = manager.cleanupSessionData()

            assertEquals(CleanupResult.Success, result)
            assertFalse(tempMsgFile.exists())
            assertFalse(tempChunkFile.exists())
            assertTrue(exportedFile.exists())
        } finally {
            sandbox.deleteRecursively()
        }
    }

    @Test
    fun sessionManagerRecordsPartialCleanupFailureHonestly() {
        val failingCleaner = object : TempStorageCleaner {
            override fun cleanupSessionData(): CleanupResult = CleanupResult.PartialFailure(failedCount = 2)
        }
        val sessionManager = SessionManager(
            storageCleaner = failingCleaner,
            ioDispatcher = Dispatchers.Unconfined,
        )

        sessionManager.runStartupCleanup()

        val state = sessionManager.uiState.value
        assertEquals(CleanupStatus.FAILED, state.cleanupStatus)
        assertEquals(2, state.failedCleanupCount)
        assertEquals(ConnectionStatus.IDLE, state.connectionStatus)
    }

    @Test
    fun sessionManagerOpensAndDismissesPhase1RolePreview() {
        val cleanCleaner = object : TempStorageCleaner {
            override fun cleanupSessionData(): CleanupResult = CleanupResult.Success
        }
        val sessionManager = SessionManager(
            storageCleaner = cleanCleaner,
            ioDispatcher = Dispatchers.Unconfined,
        )

        sessionManager.openPhase1RolePreview(SessionRole.HOST)
        assertEquals(SessionRole.HOST, sessionManager.uiState.value.previewRoleDialog)

        sessionManager.dismissPhase1RolePreview()
        assertNull(sessionManager.uiState.value.previewRoleDialog)
    }
}
