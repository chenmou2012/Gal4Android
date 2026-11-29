package com.gal4mac.core.localsend

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class LocalSendReceiverTest {
    private lateinit var root: File
    private var receiver: LocalSendReceiver? = null
    private var port = 0
    private var accept = true
    private val finished = mutableListOf<String>()
    private var lastOffer: Offer? = null

    private val sender = DeviceInfo(alias = "Mac", fingerprint = "sender")

    @Before fun setUp() {
        root = Files.createTempDirectory("gal4android-ls").toFile()
        receiver = LocalSendReceiver(
            device = DeviceInfo(alias = "Phone", fingerprint = "receiver"),
            rootDir = root,
            approve = { lastOffer = it; accept },
            listener = object : ReceiveListener { override fun onFinished(folder: String) { finished += folder } },
            port = 0,
        )
        port = receiver!!.start()
    }

    @After fun tearDown() { receiver?.close(); root.deleteRecursively() }

    private class Reply(val status: Int, val body: String)

    private fun post(path: String, body: ByteArray): Reply {
        val c = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.setFixedLengthStreamingMode(body.size)
        c.outputStream.use { it.write(body) }
        val stream = if (c.responseCode < 400) c.inputStream else c.errorStream
        return Reply(c.responseCode, stream?.readBytes()?.decodeToString() ?: "")
    }

    private fun prepare(vararg files: Pair<String, String>): Reply {
        val metas = files.mapIndexed { i, (name, content) ->
            "f$i" to FileMeta("f$i", name, content.toByteArray().size.toLong())
        }.toMap()
        val body = protocolJson.encodeToString(PrepareUploadRequest.serializer(), PrepareUploadRequest(sender, metas))
        return post("/api/localsend/v2/prepare-upload", body.toByteArray())
    }

    private fun tokens(reply: Reply) = protocolJson.decodeFromString(PrepareUploadResponse.serializer(), reply.body)

    private fun upload(session: PrepareUploadResponse, id: String, content: String, token: String? = null) =
        post("/api/localsend/v2/upload?sessionId=${session.sessionId}&fileId=$id&token=${token ?: session.files[id]}", content.toByteArray())

    @Test fun infoIsServed() {
        val c = URL("http://127.0.0.1:$port/api/localsend/v2/info").openConnection() as HttpURLConnection
        val info = protocolJson.decodeFromString(DeviceInfo.serializer(), c.inputStream.readBytes().decodeToString())
        assertEquals("Phone", info.alias)
    }

    @Test fun receivesFolderAndReportsIt() {
        val reply = prepare("Game/data.xp3" to "hello", "Game/sub/a.txt" to "world")
        assertEquals(200, reply.status)
        assertEquals("Game", lastOffer?.folderName)
        val session = tokens(reply)

        assertEquals(200, upload(session, "f0", "hello").status)
        assertTrue(finished.isEmpty())
        assertEquals(200, upload(session, "f1", "world").status)

        assertEquals(listOf("Game"), finished)
        assertEquals("hello", File(root, "Game/data.xp3").readText())
        assertEquals("world", File(root, "Game/sub/a.txt").readText())
        assertFalse(File(root, "Game/data.xp3.part").exists())
    }

    @Test fun declinedOfferReturns403() {
        accept = false
        assertEquals(403, prepare("Game/a" to "x").status)
        assertTrue(root.listFiles().isNullOrEmpty())
    }

    @Test fun rejectsPathTraversal() {
        assertEquals(400, prepare("../evil.txt" to "x").status)
        assertEquals(400, prepare("Game/../../evil.txt" to "x").status)
        assertFalse(File(root.parentFile, "evil.txt").exists())
    }

    @Test fun rejectsWrongToken() {
        val session = tokens(prepare("Game/a" to "x"))
        assertEquals(403, upload(session, "f0", "x", token = "bad").status)
        assertFalse(File(root, "Game/a").exists())
    }

    @Test fun rejectsSizeMismatch() {
        val session = tokens(prepare("Game/a" to "12345"))
        assertEquals(400, upload(session, "f0", "123").status)
        assertFalse(File(root, "Game/a").exists())
        assertFalse(File(root, "Game/a.part").exists())
    }

    @Test fun resendSkipsFilesAlreadyComplete() {
        val first = tokens(prepare("Game/a" to "aaa", "Game/b" to "bbb"))
        upload(first, "f0", "aaa")
        // 第二个文件没传完就中断，对方取消
        post("/api/localsend/v2/cancel?sessionId=${first.sessionId}", ByteArray(0))

        val second = tokens(prepare("Game/a" to "aaa", "Game/b" to "bbb"))
        assertEquals(setOf("f1"), second.files.keys)
        upload(second, "f1", "bbb")
        assertEquals(listOf("Game"), finished)
    }

    @Test fun fullyPresentFolderReturns204() {
        File(root, "Game").mkdirs()
        File(root, "Game/a").writeText("aaa")
        assertEquals(204, prepare("Game/a" to "aaa").status)
        assertEquals(listOf("Game"), finished)
    }

    @Test fun secondSessionIsRejectedWhileBusy() {
        prepare("Game/a" to "x")
        assertEquals(409, prepare("Other/b" to "y").status)
    }

    @Test fun receivingMarkerExistsDuringSessionAndRemovedOnFinish() {
        val session = tokens(prepare("Game/a" to "aaa", "Game/b" to "bbb"))
        val marker = File(root, "Game/${LocalSendReceiver.RECEIVING_MARKER}")
        assertTrue(marker.exists())

        assertEquals(200, upload(session, "f0", "aaa").status)
        assertTrue(marker.exists())

        assertEquals(200, upload(session, "f1", "bbb").status)
        assertFalse(marker.exists())
    }

    @Test fun concurrentPrepareWhileAwaitingApprovalReturns409Immediately() {
        val enteredApprove = CountDownLatch(1)
        val allowFinish = CountDownLatch(1)
        var concurrentPort = 0
        val firstStatus = AtomicInteger(-1)
        val gated = LocalSendReceiver(
            device = DeviceInfo(alias = "Phone", fingerprint = "gated"),
            rootDir = Files.createTempDirectory("gal4android-ls-gated").toFile().apply { deleteOnExit() },
            approve = {
                enteredApprove.countDown()
                allowFinish.await(5, TimeUnit.SECONDS)
                true
            },
            listener = object : ReceiveListener {},
            port = 0,
        )
        concurrentPort = gated.start()
        try {
            fun sendPrepare(name: String): Reply {
                val metas = mapOf("f0" to FileMeta("f0", "$name/a", 1))
                val body = protocolJson.encodeToString(PrepareUploadRequest.serializer(), PrepareUploadRequest(sender, metas)).toByteArray()
                val c = URL("http://127.0.0.1:$concurrentPort/api/localsend/v2/prepare-upload").openConnection() as HttpURLConnection
                c.requestMethod = "POST"
                c.doOutput = true
                c.setFixedLengthStreamingMode(body.size)
                c.outputStream.use { it.write(body) }
                val stream = if (c.responseCode < 400) c.inputStream else c.errorStream
                return Reply(c.responseCode, stream?.readBytes()?.decodeToString() ?: "")
            }

            val firstThread = Thread { firstStatus.set(sendPrepare("First").status) }
            firstThread.start()
            assertTrue(enteredApprove.await(5, TimeUnit.SECONDS))

            val second = sendPrepare("Second")
            assertEquals(409, second.status)

            allowFinish.countDown()
            firstThread.join(5000)
            assertEquals(200, firstStatus.get())
        } finally {
            allowFinish.countDown()
            gated.close()
        }
    }
}
