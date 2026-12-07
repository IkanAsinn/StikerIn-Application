package com.ikanasinn.stikerin.core.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ikanasinn.stikerin.core.data.file.FileStore
import com.ikanasinn.stikerin.core.data.render.AnimatedStickerRenderer
import com.ikanasinn.stikerin.core.data.render.StickerRenderer
import com.ikanasinn.stikerin.core.media.FrameSource
import com.ikanasinn.stikerin.core.webp.AnimatedFitResult
import com.ikanasinn.stikerin.core.webp.AnimatedSizeFitter
import com.ikanasinn.stikerin.core.webp.AnimatedStickerEncoder
import com.ikanasinn.stikerin.core.webp.FramePlan
import com.ikanasinn.stikerin.core.webp.FrameStream
import com.ikanasinn.stikerin.core.fonts.TypefaceResolver
import com.ikanasinn.stikerin.core.data.repository.Clock
import com.ikanasinn.stikerin.core.data.repository.OfflinePackRepository
import com.ikanasinn.stikerin.core.data.repository.OfflineStickerRepository
import com.ikanasinn.stikerin.core.data.sync.OfflinePackSyncStore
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

/** Solid frames, one color per 100 ms, so tests can tell which time a frame came from. */
class FakeFrameSource(
    override val width: Int = 640,
    override val height: Int = 480,
    override val durationMs: Long = 6_000,
) : FrameSource {
    var closed = false
    /** Calls to [forEachFrame]: each one is a decoding pass over the clip. */
    var passes = 0
    /** Called before each frame is handed over. */
    var onFrame: (index: Int) -> Unit = {}
    override fun forEachFrame(timesMs: List<Long>, maxSize: Int, action: (Int, Bitmap) -> Unit) {
        passes++
        timesMs.forEachIndexed { i, t ->
            onFrame(i)
            val shade = ((t / 100) % 256).toInt()
            action(i, Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(shade, 0, 0)) })
        }
    }
    override fun close() {
        closed = true
    }
}

/** Fits like the real encoder, with each frame "costing" [bytesPerFrame]. */
class FakeAnimatedEncoder : AnimatedStickerEncoder {
    var bytesPerFrame = 1_000
    /** Frames passed to the last encode. */
    val lastFrames = mutableListOf<Bitmap>()
    var encodes = 0
    /** Thrown by every encode when set, like the native encoder failing. */
    var failure: Throwable? = null
    override fun encode(frameCount: Int, sourceFps: Int, frames: FrameStream, maxBytes: Int): AnimatedFitResult =
        AnimatedSizeFitter.fit(frameCount, sourceFps, maxBytes) { plan, quality -> encodeOnce(plan, quality, frames) }

    override fun encodeOnce(plan: FramePlan, quality: Int, frames: FrameStream): ByteArray {
        encodes++
        failure?.let { throw it }
        lastFrames.clear()
        frames.frames(plan.indices) { lastFrames += it }
        return ByteArray(plan.indices.size * bytesPerFrame * quality / 75)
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
    protected val frameSource = FakeFrameSource()
    protected val animatedEncoder = FakeAnimatedEncoder()
    protected val animated = AnimatedStickerRenderer(renderer, { frameSource }, animatedEncoder)
    protected lateinit var packs: OfflinePackRepository
    protected lateinit var stickers: OfflineStickerRepository
    protected lateinit var syncStore: OfflinePackSyncStore

    @Before
    fun setUpRepositories() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, StikerinDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        fileStore = FileStore(tempFolder.newFolder("packs"))
        packs = OfflinePackRepository(
            db.packDao(), db.stickerDao(), db.syncDao(), fileStore, trayMaker, renderer, animated, RoomTransactionRunner(db), io, clock,
        )
        stickers = OfflineStickerRepository(
            db.packDao(), db.stickerDao(), fileStore, encoder, trayMaker, renderer, animated, RoomTransactionRunner(db), io, clock,
        )
        syncStore = OfflinePackSyncStore(
            db.packDao(), db.stickerDao(), db.syncDao(), fileStore, encoder, trayMaker, renderer, animated,
            RoomTransactionRunner(db), io, clock,
        )
    }

    @After
    fun closeDb() = db.close()

    protected fun bitmap(color: Int = Color.BLUE): Bitmap =
        Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
}
