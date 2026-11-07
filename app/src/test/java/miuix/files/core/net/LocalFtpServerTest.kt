package miuix.files.core.net

import org.apache.commons.net.ftp.FTPClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.random.Random

class LocalFtpServerTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var root: File
    private lateinit var server: LocalFtpServer

    @Before
    fun start() {
        root = temp.newFolder("raiz")
        File(root, "pasta com espaço").mkdir()
        File(root, "pasta com espaço/ação.txt").writeText("olá")
        server = LocalFtpServer(root, 0, "usuario", "segredo", allowAnonymous = true).apply { start() }
    }

    @After
    fun stop() = server.close()

    private fun connection(user: String = "usuario") =
        RemoteConnection("t", "t", RemoteProtocol.FTP, "127.0.0.1", server.boundPort, "", user)

    private fun client(user: String = "usuario", password: String = "segredo") =
        FtpRemoteClient(connection(user), password)

    @Test
    fun listsAndNavigatesUnicodeNames() = client().use { ftp ->
        val dir = ftp.list("/").single()
        assertEquals("pasta com espaço", dir.name)
        assertTrue(dir.isDirectory)
        val file = ftp.list(dir.path).single()
        assertEquals("ação.txt", file.name)
        assertEquals(4L, file.size)
    }

    @Test
    fun transfersBothWaysWithProgress() = client().use { ftp ->
        val data = Random.nextBytes(3 * 1024 * 1024 + 17)
        var uploaded = 0L
        ftp.upload("/grande.bin", data.inputStream(), data.size.toLong()) { uploaded = it }
        assertEquals(data.size.toLong(), uploaded)
        assertArrayEquals(data, File(root, "grande.bin").readBytes())

        val out = ByteArrayOutputStream()
        var downloaded = 0L
        ftp.download("/grande.bin", out) { downloaded = it }
        assertEquals(data.size.toLong(), downloaded)
        assertArrayEquals(data, out.toByteArray())

        ftp.delete("/grande.bin")
        assertFalse(File(root, "grande.bin").exists())
    }

    @Test
    fun wrongPasswordIsRejected() {
        val e = assertThrows(RemoteException::class.java) { client(password = "errada") }
        assertEquals("Usuário ou senha incorretos", e.message)
    }

    @Test
    fun anonymousIsReadOnly() = client(user = "", password = "").use { ftp ->
        assertEquals(1, ftp.list("/").size)
        assertThrows(IOException::class.java) { ftp.upload("/x.txt", "x".byteInputStream(), 1) {} }
        assertFalse(File(root, "x.txt").exists())
    }

    @Test
    fun anonymousIsRefusedWhenDisabled() {
        val closed = LocalFtpServer(root, 0, "usuario", "segredo", allowAnonymous = false).apply { start() }
        closed.use {
            val connection = connection("").copy(port = it.boundPort)
            assertThrows(RemoteException::class.java) { FtpRemoteClient(connection, "") }
        }
    }

    @Test
    fun cannotLeaveRoot() {
        val secret = File(temp.root, "fora.txt").apply { writeText("secreto") }
        Files.createSymbolicLink(File(root, "atalho").toPath(), temp.root.toPath())
        val ftp = FTPClient()
        ftp.connect("127.0.0.1", server.boundPort)
        assertTrue(ftp.login("usuario", "segredo"))
        ftp.enterLocalPassiveMode()
        assertTrue(ftp.changeWorkingDirectory("../../.."))
        assertEquals("/", ftp.printWorkingDirectory())
        assertFalse(ftp.changeWorkingDirectory("/atalho"))
        assertTrue(ftp.retrieveFileStream("/atalho/fora.txt") == null)
        assertTrue(ftp.retrieveFileStream("/../fora.txt") == null)
        assertFalse(ftp.deleteFile("/atalho/fora.txt"))
        assertTrue(secret.exists())
        ftp.disconnect()
    }

    @Test
    fun commandsRequireLogin() {
        val ftp = FTPClient()
        ftp.connect("127.0.0.1", server.boundPort)
        assertEquals(530, ftp.sendCommand("PWD"))
        assertEquals(530, ftp.sendCommand("RETR", "x"))
        ftp.disconnect()
    }

    @Test
    fun resumesUploadAndDownload() {
        File(root, "r.txt").writeText("abcdef")
        val ftp = FTPClient()
        ftp.connect("127.0.0.1", server.boundPort)
        assertTrue(ftp.login("usuario", "segredo"))
        ftp.enterLocalPassiveMode()
        ftp.restartOffset = 3
        val out = ByteArrayOutputStream()
        assertTrue(ftp.retrieveFile("r.txt", out))
        assertEquals("def", out.toString())
        ftp.restartOffset = 2
        assertTrue(ftp.storeFile("r.txt", "XY".byteInputStream()))
        assertEquals("abXY", File(root, "r.txt").readText())
        assertTrue(ftp.appendFile("r.txt", "Z".byteInputStream()))
        assertEquals("abXYZ", File(root, "r.txt").readText())
        assertEquals(1, ftp.listFiles().count { it.name == "r.txt" })
        ftp.disconnect()
    }
}
