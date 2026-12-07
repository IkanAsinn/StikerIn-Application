package com.ikanasinn.stikerin.core.sync

import android.content.Intent
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.data.repository.Clock
import com.ikanasinn.stikerin.core.sync.auth.Account
import com.ikanasinn.stikerin.core.sync.auth.AuthRepository
import com.ikanasinn.stikerin.core.sync.auth.SignedOutException
import com.ikanasinn.stikerin.core.sync.engine.SyncEngine
import com.ikanasinn.stikerin.core.sync.work.RunOutcome
import com.ikanasinn.stikerin.core.sync.work.SyncError
import com.ikanasinn.stikerin.core.sync.work.SyncRunner
import com.ikanasinn.stikerin.core.sync.work.SyncScheduler
import com.ikanasinn.stikerin.core.sync.work.SyncStatusStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException

class FakeAuthRepository(subject: String? = "sub-1") : AuthRepository {
    override val account = MutableStateFlow(subject?.let { Account(it) })
    var nextSubject: String? = "sub-1"
    var signInSucceeds = true
    var tokenError: Exception? = null

    override suspend fun createSignInIntent() = Intent()

    override suspend fun completeSignIn(result: Intent?): Boolean {
        if (signInSucceeds) account.value = Account(nextSubject)
        return signInSucceeds
    }

    override suspend fun accessToken(forceRefresh: Boolean): String {
        tokenError?.let { throw it }
        return "token"
    }

    override suspend fun signOut() {
        account.value = null
    }
}

class FakeScheduler : SyncScheduler {
    override val isRunning: Flow<Boolean> = flowOf(false)
    var soon = 0
    var now = 0
    var periodic = 0
    var cancelled = 0
    override fun syncSoon(delaySeconds: Long) { soon++ }
    override fun syncNow() { now++ }
    override fun schedulePeriodic() { periodic++ }
    override fun cancelAll() { cancelled++ }
}

@RunWith(RobolectricTestRunner::class)
class SyncRunnerTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val api = FakeStikerinApi()
    private val auth = FakeAuthRepository()
    private lateinit var store: FakePackSyncStore
    private lateinit var status: SyncStatusStore
    private lateinit var runner: SyncRunner

    @Before
    fun setUp() {
        store = FakePackSyncStore(temp.newFolder("phone"))
        status = SyncStatusStore(PreferenceDataStoreFactory.create(scope = scope) { File(temp.root, "backup.preferences_pb") })
        val engine = SyncEngine(store, api, com.ikanasinn.stikerin.core.testing.FakeFontRepository(), status, temp.newFolder("staging")) { it }
        runner = SyncRunner(auth, engine, api, status, object : Clock() { override fun now() = 42L })
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun success_recordsTimeAndUsage() = runTest {
        assertThat(runner.run()).isEqualTo(RunOutcome.Done)

        val record = status.record.first()
        assertThat(record.lastSuccessAt).isEqualTo(42L)
        assertThat(record.lastError).isNull()
        assertThat(record.quotaBytes).isEqualTo(1000)
    }

    @Test
    fun signedOut_doesNothing() = runTest {
        auth.account.value = null
        store.edit(com.ikanasinn.stikerin.core.data.sync.BackupPack("p1", "A", "B", false, null, emptyList()))

        assertThat(runner.run()).isEqualTo(RunOutcome.Done)
        assertThat(api.pack("p1")).isNull()
    }

    @Test
    fun quotaFull_isRecordedWithoutRetry() = runTest {
        api.quotaFull = true
        store.edit(com.ikanasinn.stikerin.core.data.sync.BackupPack("p1", "A", "B", false, store.file("t.png", byteArrayOf(1)), emptyList()))

        assertThat(runner.run()).isEqualTo(RunOutcome.Done)
        assertThat(status.record.first().lastError).isEqualTo(SyncError.QuotaFull)
    }

    @Test
    fun networkError_isRetried() = runTest {
        val failing = object : com.ikanasinn.stikerin.core.sync.api.StikerinApi by api {
            override suspend fun packsChangedSince(since: String?) = throw IOException("offline")
        }
        val engine = SyncEngine(store, failing, com.ikanasinn.stikerin.core.testing.FakeFontRepository(), status, temp.newFolder("s2")) { it }
        val offline = SyncRunner(auth, engine, failing, status, Clock())

        assertThat(offline.run()).isEqualTo(RunOutcome.Retry)
        assertThat(status.record.first().lastError).isEqualTo(SyncError.Network)
    }

    @Test
    fun revokedSignIn_isRecorded() = runTest {
        val revoked = object : com.ikanasinn.stikerin.core.sync.api.StikerinApi by api {
            override suspend fun packsChangedSince(since: String?) = throw SignedOutException()
        }
        val engine = SyncEngine(store, revoked, com.ikanasinn.stikerin.core.testing.FakeFontRepository(), status, temp.newFolder("s3")) { it }

        assertThat(SyncRunner(auth, engine, revoked, status, Clock()).run()).isEqualTo(RunOutcome.Done)
        assertThat(status.record.first().lastError).isEqualTo(SyncError.SignedOut)
    }

    @Test
    fun signInWithAnotherAccount_forgetsTheOldServer() = runTest {
        val scheduler = FakeScheduler()
        val config = SyncConfig("https://auth.stikerin.test/", "c", "x:/r", "https://api.stikerin.test/")
        val manager = DefaultBackupManager(config, auth, store, status, scheduler, api)
        status.setAccountSubject("sub-1")
        store.edit(com.ikanasinn.stikerin.core.data.sync.BackupPack("p1", "A", "B", false, null, emptyList()))
        store.markSynced("p1", 1, 1)

        auth.nextSubject = "sub-1"
        manager.completeSignIn(Intent())
        assertThat(store.syncStates().single().remoteVersion).isEqualTo(1)

        auth.nextSubject = "sub-2"
        manager.completeSignIn(Intent())
        assertThat(store.syncStates().single().remoteVersion).isNull()
        assertThat(status.accountSubject()).isEqualTo("sub-2")
        assertThat(scheduler.now).isEqualTo(2)
    }

    @Test
    fun deleteBackup_deletesAccountAndSignsOut() = runTest {
        val scheduler = FakeScheduler()
        val config = SyncConfig("https://auth.stikerin.test/", "c", "x:/r", "https://api.stikerin.test/")
        val manager = DefaultBackupManager(config, auth, store, status, scheduler, api)

        manager.deleteBackup()

        assertThat(api.accountDeleted).isTrue()
        assertThat(auth.account.value).isNull()
        assertThat(scheduler.cancelled).isEqualTo(1)
    }

    @Test
    fun config_withExampleValues_isNotConfigured() {
        assertThat(SyncConfig("https://auth.example.com/x/", "c", "x:/r", "https://api.example.com/").isConfigured).isFalse()
        assertThat(SyncConfig("https://auth.stikerin.test/", "c", "x:/r", "https://api.stikerin.test/").isConfigured).isTrue()
    }
}
