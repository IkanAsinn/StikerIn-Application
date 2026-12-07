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
import kotlinx.coroutines.async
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
        runner = SyncRunner(auth, engine, api, store, status, object : Clock() { override fun now() = 42L }, MutableStateFlow(true))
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
        val offline = SyncRunner(auth, engine, failing, store, status, Clock(), MutableStateFlow(true))

        assertThat(offline.run()).isEqualTo(RunOutcome.Retry)
        assertThat(status.record.first().lastError).isEqualTo(SyncError.Network)
    }

    @Test
    fun revokedSignIn_isRecorded() = runTest {
        val revoked = object : com.ikanasinn.stikerin.core.sync.api.StikerinApi by api {
            override suspend fun packsChangedSince(since: String?) = throw SignedOutException()
        }
        val engine = SyncEngine(store, revoked, com.ikanasinn.stikerin.core.testing.FakeFontRepository(), status, temp.newFolder("s3")) { it }

        assertThat(SyncRunner(auth, engine, revoked, store, status, Clock(), MutableStateFlow(true)).run()).isEqualTo(RunOutcome.Done)
        assertThat(status.record.first().lastError).isEqualTo(SyncError.SignedOut)
    }

    @Test
    fun anotherAccount_forgetsTheOldServerBeforeSyncing() = runTest {
        store.edit(com.ikanasinn.stikerin.core.data.sync.BackupPack("p1", "A", "B", false, null, emptyList()))
        api.userId = "user-1"
        runner.run()
        assertThat(store.syncStates().single().remoteVersion).isEqualTo(1)
        assertThat(status.accountId()).isEqualTo("user-1")

        // Same account again: nothing is forgotten, nothing new is uploaded.
        val uploads = api.uploads
        runner.run()
        assertThat(store.syncStates().single().remoteVersion).isEqualTo(1)
        assertThat(api.uploads).isEqualTo(uploads)

        // Another account (another server): the pack is new to it and goes up again.
        val other = FakeStikerinApi().apply { userId = "user-2" }
        val engine = SyncEngine(store, other, com.ikanasinn.stikerin.core.testing.FakeFontRepository(), status, temp.newFolder("s4")) { it }
        SyncRunner(auth, engine, other, store, status, Clock(), MutableStateFlow(true)).run()
        assertThat(status.accountId()).isEqualTo("user-2")
        assertThat(other.pack("p1")).isNotNull()
        assertThat(store.syncStates().single().remoteVersion).isEqualTo(1)
    }

    @Test
    fun twoRunsAtOnce_neverOverlap() = runTest {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        api.pullGate = gate
        val first = scope.async { runner.run() }
        val second = scope.async { runner.run() }
        kotlinx.coroutines.withTimeout(5_000) { while (api.activePulls == 0) kotlinx.coroutines.delay(10) }
        kotlinx.coroutines.delay(100)
        assertThat(api.activePulls).isEqualTo(1)

        gate.complete(Unit)
        assertThat(first.await()).isEqualTo(RunOutcome.Done)
        assertThat(second.await()).isEqualTo(RunOutcome.Done)
        assertThat(api.maxActivePulls).isEqualTo(1)
    }

    @Test
    fun run_waitsUntilOldPacksHaveTheirNewIds() = runTest {
        val ready = MutableStateFlow(false)
        val engine = SyncEngine(store, api, com.ikanasinn.stikerin.core.testing.FakeFontRepository(), status, temp.newFolder("s5")) { it }
        val waiting = SyncRunner(auth, engine, api, store, status, Clock(), ready)
        store.edit(com.ikanasinn.stikerin.core.data.sync.BackupPack("p1", "A", "B", false, null, emptyList()))

        val run = scope.async { waiting.run() }
        kotlinx.coroutines.delay(200)
        assertThat(api.pack("p1")).isNull()

        ready.value = true
        assertThat(run.await()).isEqualTo(RunOutcome.Done)
        assertThat(api.pack("p1")).isNotNull()
    }

    @Test
    fun tooManyRequests_isRetried() = runTest {
        val limited = object : com.ikanasinn.stikerin.core.sync.api.StikerinApi by api {
            override suspend fun packsChangedSince(since: String?) =
                throw com.ikanasinn.stikerin.core.sync.api.ApiException.Http(429, "slow down")
        }
        val engine = SyncEngine(store, limited, com.ikanasinn.stikerin.core.testing.FakeFontRepository(), status, temp.newFolder("s6")) { it }

        assertThat(SyncRunner(auth, engine, limited, store, status, Clock(), MutableStateFlow(true)).run()).isEqualTo(RunOutcome.Retry)
    }

    @Test
    fun completeSignIn_startsASync() = runTest {
        val scheduler = FakeScheduler()
        val config = SyncConfig("https://auth.stikerin.test/", "c", "x:/r", "https://api.stikerin.test/")
        val manager = DefaultBackupManager(config, auth, store, status, scheduler, api)

        assertThat(manager.completeSignIn(Intent())).isTrue()
        assertThat(scheduler.now).isEqualTo(1)
    }

    @Test
    fun deleteBackup_failing_keepsSyncingAndSignedIn() = runTest {
        val scheduler = FakeScheduler()
        val config = SyncConfig("https://auth.stikerin.test/", "c", "x:/r", "https://api.stikerin.test/")
        val offline = object : com.ikanasinn.stikerin.core.sync.api.StikerinApi by api {
            override suspend fun deleteAccount() = throw IOException("offline")
        }
        val manager = DefaultBackupManager(config, auth, store, status, scheduler, offline)

        val result = runCatching { manager.deleteBackup() }

        assertThat(result.exceptionOrNull()).isInstanceOf(IOException::class.java)
        assertThat(auth.account.value).isNotNull()
        assertThat(scheduler.cancelled).isEqualTo(1)
        assertThat(scheduler.periodic).isEqualTo(1)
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
