package ai.sahu.heysahu.models

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VerifiedModelDownloadTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var bytes: ByteArray
    private lateinit var entry: ModelCatalog.Entry
    private lateinit var part: File
    private val hits = AtomicInteger()
    private var lastRange: String? = null
    private var mode = "normal"
    private val stalled = java.util.concurrent.CountDownLatch(1)
    private val releaseStall = java.util.concurrent.CountDownLatch(1)
    private val engine = VerifiedModelDownload(allowLocalTestHttp = true)
    private val plenty = { 10_000_000_000L }
    @Before fun setup() {
        bytes = ByteArray(300_000) { (it % 251).toByte() }
        val original = tmp.newFile("original").apply { writeBytes(bytes) }
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/model") { exchange ->
            val hit = hits.incrementAndGet()
            lastRange = exchange.requestHeaders.getFirst("Range")
            when {
                mode == "stall" -> {
                    exchange.sendResponseHeaders(200, bytes.size.toLong()); exchange.responseBody.flush()
                    stalled.countDown(); releaseStall.await(5, java.util.concurrent.TimeUnit.SECONDS)
                    try { exchange.responseBody.close() } catch (_: IOException) { }; exchange.close()
                }
                mode == "missing" -> { exchange.sendResponseHeaders(404, -1); exchange.close() }
                mode == "unauthorized" -> { exchange.sendResponseHeaders(403, -1); exchange.close() }
                mode == "retry" && hit == 1 -> { exchange.sendResponseHeaders(503, -1); exchange.close() }
                mode == "redirect" -> { exchange.responseHeaders.add("Location", "http://example.com/unsafe"); exchange.sendResponseHeaders(302, -1); exchange.close() }
                else -> {
                    val start = if (mode == "ignore") 0 else lastRange?.removePrefix("bytes=")?.substringBefore('-')?.toInt() ?: 0
                    val ranged = lastRange != null && mode != "ignore"
                    if (ranged) exchange.responseHeaders.add("Content-Range", "bytes ${if (mode == "bad-range") 0 else start}-${bytes.size-1}/${bytes.size}")
                    exchange.sendResponseHeaders(if (ranged) 206 else 200, (bytes.size-start).toLong())
                    try { exchange.responseBody.use { it.write(bytes, start, if (mode == "truncated") (bytes.size-start)/2 else bytes.size-start) } }
                    catch (_: IOException) { }
                    exchange.close()
                }
            }
        }
        server.start()
        entry = ModelCatalog.GEMMA.copy(url = "http://127.0.0.1:${server.address.port}/model", downloadBytes = bytes.size.toLong(), installedBytes = bytes.size.toLong(), sha256 = ModelFiles.sha256Hex(original), target = "tiny.litertlm")
        part = tmp.newFile("model.part")
    }
    @After fun teardown() { server.stop(0) }
    @Test fun downloadsVerifiesPublishesAndReportsProgress() = runBlocking {
        val phases = mutableListOf<String>()
        engine.fetch(entry, part, plenty) { _, _, phase -> phases += phase }
        engine.publish(entry, part, tmp.root)
        assertArrayEquals(bytes, File(tmp.root, entry.target).readBytes())
        assertTrue(File(tmp.root, entry.target + ".verified").readText().contains(entry.sha256))
        assertEquals("Downloading", phases.first()); assertEquals("Verifying SHA-256", phases.last())
        assertFalse(part.exists())
    }
    @Test fun resumesPartialFileUsingAnActualRangeRequest() = runBlocking {
        part.writeBytes(bytes.copyOf(12345))
        engine.fetch(entry, part, plenty) { _, _, _ -> }
        assertEquals("bytes=12345-", lastRange); assertArrayEquals(bytes, part.readBytes())
    }
    @Test fun serverIgnoringRangeRestartsInsteadOfAppending() = runBlocking {
        mode = "ignore"; part.writeBytes(bytes.copyOf(100))
        engine.fetch(entry, part, plenty) { _, _, _ -> }
        assertArrayEquals(bytes, part.readBytes())
    }
    @Test fun rejectsInvalidRangeBeforePublishing() = runBlocking {
        mode = "bad-range"; part.writeBytes(bytes.copyOf(100))
        try { engine.fetch(entry, part, plenty) { _, _, _ -> }; fail("accepted invalid range") }
        catch (_: DownloadRejected) { }
        assertFalse(part.exists()); assertFalse(File(tmp.root, entry.target).exists())
    }
    @Test fun rejectsChecksumMismatchAndRetainsExistingInstallation() = runBlocking {
        val old = File(tmp.root, entry.target).apply { writeText("existing installation") }
        try { engine.fetch(entry.copy(sha256 = "0".repeat(64)), part, plenty) { _, _, _ -> }; fail("accepted bad checksum") }
        catch (_: DownloadRejected) { }
        assertEquals("existing installation", old.readText()); assertFalse(part.exists())
    }
    @Test fun retryAfterServerFailureSucceeds() = runBlocking {
        mode = "retry"
        try { engine.fetch(entry, part, plenty) { _, _, _ -> }; fail("accepted HTTP 503") }
        catch (e: IOException) { assertFalse(e is DownloadRejected) }
        engine.fetch(entry, part, plenty) { _, _, _ -> }
        assertEquals(2, hits.get()); assertArrayEquals(bytes, part.readBytes())
    }
    @Test fun failedDownloadIsNotInstalledAndCanResume() = runBlocking {
        mode = "truncated"
        try { engine.fetch(entry, part, plenty) { _, _, _ -> }; fail("accepted truncated data") }
        catch (_: IOException) { }
        assertFalse(File(tmp.root, entry.target).exists()); assertTrue(part.length() in 1 until bytes.size.toLong())
        mode = "normal"; engine.fetch(entry, part, plenty) { _, _, _ -> }
        assertArrayEquals(bytes, part.readBytes())
    }
    @Test fun cancellationPreservesPartialDataAndResumeWorks() = runBlocking {
        try { engine.fetch(entry, part, plenty) { done, _, phase -> if (done > 0 && phase == "Downloading") throw CancellationException() }; fail("not cancelled") }
        catch (_: CancellationException) { }
        assertTrue(part.length() in 1 until bytes.size.toLong()); assertFalse(File(tmp.root, entry.target).exists())
        engine.fetch(entry, part, plenty) { _, _, _ -> }
        assertNotNull(lastRange); assertArrayEquals(bytes, part.readBytes())
    }
    @Test fun storageChecksRejectBeforeAnyNetworkRequest() = runBlocking {
        try { engine.fetch(entry, part, { 0L }) { _, _, _ -> }; fail("ignored full storage") }
        catch (_: DownloadRejected) { }
        assertEquals(0, hits.get())
    }
    @Test fun storagePressureDuringTransferStopsSafely() = runBlocking {
        var checks = 0
        try { engine.fetch(entry, part, { if (checks++ == 0) 10_000_000_000L else 0L }) { _, _, _ -> }; fail("ignored storage pressure") }
        catch (_: DownloadRejected) { }
        assertFalse(File(tmp.root, entry.target).exists())
    }
    @Test fun verifiedCompletePartCanInstallWithoutNetwork() = runBlocking {
        part.writeBytes(bytes); server.stop(0)
        engine.fetch(entry, part, plenty) { _, _, _ -> }
        engine.publish(entry, part, tmp.root)
        assertEquals(0, hits.get()); assertArrayEquals(bytes, File(tmp.root, entry.target).readBytes())
    }
    @Test fun permanentHostFailuresProduceActionableErrors() = runBlocking {
        for (failure in listOf("missing", "unauthorized")) {
            mode = failure
            try { engine.fetch(entry, part, plenty) { _, _, _ -> }; fail("accepted $failure") }
            catch (e: DownloadRejected) { assertFalse(e.message.isNullOrBlank()) }
        }
    }
    @Test fun productionDownloaderRefusesHttpAndInsecureRedirects() = runBlocking {
        try { VerifiedModelDownload().fetch(entry, part, plenty) { _, _, _ -> }; fail("accepted insecure source") }
        catch (_: DownloadRejected) { }
        assertEquals(0, hits.get())
        mode = "redirect"
        try { engine.fetch(entry, part, plenty) { _, _, _ -> }; fail("accepted insecure redirect") }
        catch (_: DownloadRejected) { }
    }
    @Test fun cancellingABlockedSocketClosesTheTransfer() = runBlocking {
        mode = "stall"
        val transfer = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            engine.fetch(entry, part, plenty) { _, _, _ -> }
        }
        try {
            assertTrue(stalled.await(15, java.util.concurrent.TimeUnit.SECONDS))
            kotlinx.coroutines.withTimeout(15_000) { transfer.cancel(); transfer.join() } // generous: slow under a loaded full-suite run
            assertTrue(transfer.isCancelled); assertFalse(File(tmp.root, entry.target).exists())
        } finally { releaseStall.countDown(); transfer.cancel() }
    }

}
