package miuix.files.core.net

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.random.Random

class RemoteClientsTest {
    @Test
    fun uniqueNameKeepsExtension() {
        assertEquals("a.txt", uniqueFileName("a.txt") { false })
        assertEquals("a (2).txt", uniqueFileName("a.txt") { it in setOf("a.txt", "a (1).txt") })
        assertEquals(".bashrc (1)", uniqueFileName(".bashrc") { it == ".bashrc" })
    }

    @Test
    fun remotePaths() {
        assertEquals("/a", joinRemotePath("/", "a"))
        assertEquals("/a/b", joinRemotePath("/a", "b"))
        assertEquals("/", parentRemotePath("/a"))
        assertEquals("/a", parentRemotePath("/a/b"))
    }

    @Test
    fun parsesPropfindResponse() {
        val xml = """<?xml version="1.0"?>
<D:multistatus xmlns:D="DAV:">
 <D:response><D:href>/dav/fotos/</D:href><D:propstat><D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop></D:propstat></D:response>
 <D:response><D:href>/dav/fotos/sub%20pasta/</D:href><D:propstat><D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop></D:propstat></D:response>
 <D:response><D:href>http://nas:8080/dav/fotos/a%C3%A7%C3%A3o.jpg</D:href><D:propstat><D:prop><D:resourcetype/>
  <D:getcontentlength>42</D:getcontentlength><D:getlastmodified>Wed, 04 Nov 2026 12:00:00 GMT</D:getlastmodified></D:prop></D:propstat></D:response>
</D:multistatus>"""
        val entries = parseMultistatus(xml.byteInputStream(), "http://nas:8080/dav/fotos/".toHttpUrl())
        assertEquals(listOf("sub pasta", "ação.jpg"), entries.map { it.name })
        assertTrue(entries[0].isDirectory)
        assertFalse(entries[1].isDirectory)
        assertEquals(42L, entries[1].size)
        assertEquals(1793793600000L, entries[1].lastModified)
    }

    /** Roda contra servidores reais: MIUIX_TEST_<SMB|FTP|WEBDAV>=host|porta|caminho|usuário|senha */
    private fun exerciseReal(protocol: RemoteProtocol) {
        val spec = System.getenv("MIUIX_TEST_${protocol.name}")
        assumeTrue("${protocol.name} não configurado", spec != null)
        val (host, port, path, user, password) = spec!!.split('|')
        val connection = RemoteConnection("t", "t", protocol, host, port.toInt(), path, user)
        openRemoteClient(connection, password).use { client ->
            val data = Random.nextBytes(2 * 1024 * 1024 + 5)
            val dir = client.list("/").first { it.isDirectory && it.name == "sub dir ção" }.path
            val name = "envio ção ${System.nanoTime()}.bin"
            val remote = joinRemotePath(dir, name)
            client.upload(remote, data.inputStream(), data.size.toLong()) {}
            val uploaded = client.list(dir).first { it.name == name }
            assertEquals(data.size.toLong(), uploaded.size)
            assertTrue(abs(System.currentTimeMillis() - uploaded.lastModified) < 60_000)
            val out = ByteArrayOutputStream()
            var last = 0L
            client.download(remote, out) { last = it }
            assertEquals(data.size.toLong(), last)
            assertArrayEquals(data, out.toByteArray())
            client.delete(remote)
            // O Samba pode manter a entrada por instantes depois do delete-on-close
            val gone = (1..30).any {
                Thread.sleep(100)
                client.list(dir).none { it.name == name }
            }
            assertTrue(gone)
        }
    }

    @Test
    fun realSmbServer() = exerciseReal(RemoteProtocol.SMB)

    @Test
    fun realFtpServer() = exerciseReal(RemoteProtocol.FTP)

    @Test
    fun realWebDavServer() = exerciseReal(RemoteProtocol.WEBDAV)
}
