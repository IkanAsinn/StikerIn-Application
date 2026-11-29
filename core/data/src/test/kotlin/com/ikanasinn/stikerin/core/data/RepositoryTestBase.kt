package com.ikanasinn.stikerin.core.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ikanasinn.stikerin.core.data.file.FileStore
import com.ikanasinn.stikerin.core.data.render.StickerRenderer
import com.ikanasinn.stikerin.core.fonts.TypefaceResolver
import com.ikanasinn.stikerin.core.data.repository.Clock
import com.ikanasinn.stikerin.core.data.repository.OfflinePackRepository
import com.ikanasinn.stikerin.core.data.repository.OfflineStickerRepository
import com.ikanasinn.stikerin.core.database.RoomTransactionRunner
import com.ikanasinn.stikerin.core.database.StikerinDatabase
import com.ikanasinn.stikerin.core.webp.FitResult
import com.ikanasinn.stikerin.core.webp.StaticStickerEncoder
import com.ikanasinn.stikerin.core.webp.TrayIconMaker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class FakeEncoder : StaticStickerEncoder {
    var result: FitResult = FitResult.Success(ByteArray(2_000) { 7 }, quality = 90)
    var calls = 0
    var lastBitmap: Bitmap? = null
    /** Runs while "encoding", to simulate other writes happening during the slow step. */
    var duringEncode: () -> Unit = {}
    override fun encode(bitmap: Bitmap, maxBytes: Int): FitResult {
        calls++
        lastBitmap = bitmap
        duringEncode()
        return result
    }
}

class FakeTrayMaker : TrayIconMaker {
    var calls = 0
    var lastBitmap: Bitmap? = null
    override fun encode(bitmap: Bitmap): ByteArray {
        calls++
        lastBitmap = bitmap
        return ByteArray(500) { 1 }
    }
}

class FakeClock(var time: Long = 1_000L) : Clock() {
    override fun now(): Long = time++
}

abstract class RepositoryTestBase {
    @get:Rule
    val tempFolder = TemporaryFolder()

    protected lateinit var db: StikerinDatabase
    protected lateinit var fileStore: FileStore
    protected val encoder = FakeEncoder()
    protected val trayMaker = FakeTrayMaker()
    protected val clock = FakeClock()
    /** Runs the tests themselves. */
    protected val dispatcher = UnconfinedTestDispatcher()

    /**
     * The repositories' IO dispatcher. It must really switch threads, like `Dispatchers.IO` in the
     * app: with an unconfined one, work resumed by Room keeps running on Room's single transaction
     * thread, and a test that writes from inside the encoder (`duringEncode`) then waits for a
     * transaction that can only start after it returns, which hangs the build.
     */
    protected val io = Dispatchers.IO
    protected val renderer = StickerRenderer(TypefaceResolver { Typeface.DEFAULT })
    protected lateinit var packs: OfflinePackRepository
    protected lateinit var stickers: OfflineStickerRepository

    @Before
    fun setUpRepositories() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, StikerinDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        fileStore = FileStore(tempFolder.newFolder("packs"))
        packs = OfflinePackRepository(
            db.packDao(), db.stickerDao(), fileStore, trayMaker, renderer, RoomTransactionRunner(db), io, clock,
        )
        stickers = OfflineStickerRepository(
            db.packDao(), db.stickerDao(), fileStore, encoder, trayMaker, renderer, RoomTransactionRunner(db), io, clock,
        )
    }

    @After
    fun closeDb() = db.close()

    protected fun bitmap(color: Int = Color.BLUE): Bitmap =
        Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
}
