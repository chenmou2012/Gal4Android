package com.gal4mac.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.ServerSocket
import java.nio.file.Files

class RunnerDownloaderTest {
    private lateinit var root: File
    private lateinit var source: File

    @Before fun setUp() {
        root = Files.createTempDirectory("gal4android-dl").toFile()
        source = File(root, "runner.apk").apply { writeText("fake apk") }
    }

    @After fun tearDown() { root.deleteRecursively() }

    private fun download(sha256: String) = RunnerDownload(
        version = "1",
        url = source.toURI().toString(),
        sizeBytes = source.length(),
        sha256 = sha256,
        source = "test",
        targetSdk = 34,
    )

    @Test fun downloadsAndVerifiesChecksum() {
        val expected = RunnerDownloader.sha256(source)
        var lastProgress = 0L
        val file = RunnerDownloader.download(download(expected), File(root, "out")) { done, _ -> lastProgress = done }
        assertEquals("fake apk", file.readText())
        assertEquals(source.length(), lastProgress)
    }

    @Test fun rejectsChecksumMismatchAndLeavesNoFile() {
        val out = File(root, "out")
        try {
            RunnerDownloader.download(download("0".repeat(64)), out)
            fail("应当校验失败")
        } catch (e: ChecksumMismatchException) {
            assertFalse(File(out, "runner.apk").exists())
            assertFalse(File(out, "runner.apk.part").exists())
        }
    }

    @Test fun reusesVerifiedFile() {
        val expected = RunnerDownloader.sha256(source)
        val out = File(root, "out")
        RunnerDownloader.download(download(expected), out)
        source.delete()
        assertTrue(RunnerDownloader.download(download(expected), out).exists())
        assertFalse(source.exists())
    }

    @Test fun resumeAtOffsetOneWithoutContentLengthNeverDividesByZero() {
        val out = File(root, "out").apply { mkdirs() }
        val partial = File(out, "runner.apk.part").apply { writeText("f") }
        val expected = RunnerDownloader.sha256(source)
        val totals = mutableListOf<Long>()

        ServerSocket(0).use { server ->
            val thread = Thread {
                server.accept().use { client ->
                    val reader = client.getInputStream().bufferedReader()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    client.getOutputStream().use { output ->
                        output.write("HTTP/1.1 206 Partial Content\r\nConnection: close\r\n\r\nake apk".toByteArray())
                    }
                }
            }
            thread.start()
            val file = RunnerDownloader.download(
                RunnerDownload(
                    version = "1",
                    url = "http://127.0.0.1:${server.localPort}/runner.apk",
                    sizeBytes = 0L,
                    sha256 = expected,
                    source = "test",
                    targetSdk = 34,
                ),
                out,
            ) { downloaded, total ->
                assertTrue("total must remain positive, was $total", total > 0L)
                assertTrue("total ($total) must be >= downloaded ($downloaded)", total >= downloaded)
                totals += total
            }
            thread.join(5000)
            assertEquals("fake apk", file.readText())
            assertFalse(partial.exists())
            assertTrue(totals.isNotEmpty())
        }
    }
}
