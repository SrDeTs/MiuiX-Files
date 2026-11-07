package miuix.files.core.net

import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import org.w3c.dom.Element
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory

/** WebDAV com autenticação Basic. [RemoteConnection.host] guarda a URL da pasta raiz. */
class WebDavRemoteClient(connection: RemoteConnection, password: String) : RemoteClient {
    private val base: HttpUrl = connection.host.trim().toHttpUrlOrNull()
        ?: throw RemoteException("URL inválida")
    private val authorization: String? =
        connection.username.takeIf { it.isNotBlank() }?.let { Credentials.basic(it, password, Charsets.UTF_8) }
    private val http = OkHttpClient.Builder()
        .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    private fun url(path: String, directory: Boolean = false): HttpUrl {
        val builder = base.newBuilder()
        if (base.pathSegments.lastOrNull() == "") builder.removePathSegment(base.pathSize - 1)
        path.split('/').filter { it.isNotEmpty() }.forEach(builder::addPathSegment)
        if (directory) builder.addPathSegment("")
        return builder.build()
    }

    private fun request(url: HttpUrl): Request.Builder =
        Request.Builder().url(url).apply { authorization?.let { header("Authorization", it) } }

    private fun Response.requireSuccess() {
        if (isSuccessful) return
        val message = when (code) {
            401 -> "Usuário ou senha incorretos"
            403 -> "Acesso negado"
            404 -> "Pasta ou arquivo não encontrado"
            else -> "Erro HTTP $code"
        }
        close()
        throw RemoteException(message)
    }

    override fun list(path: String): List<RemoteEntry> {
        val dirUrl = url(path, directory = true)
        val call = request(dirUrl)
            .header("Depth", "1")
            .method("PROPFIND", PROPFIND_BODY.toRequestBody(XML))
            .build()
        return http.newCall(call).execute().use { response ->
            response.requireSuccess()
            parseMultistatus(response.body!!.byteStream(), dirUrl)
        }.map { it.copy(path = joinRemotePath(path, it.name)) }.sortedForDisplay()
    }

    override fun download(path: String, target: OutputStream, onBytes: (Long) -> Unit) {
        http.newCall(request(url(path)).build()).execute().use { response ->
            response.requireSuccess()
            response.body!!.byteStream().pumpTo(target, onBytes)
        }
    }

    override fun upload(path: String, source: InputStream, length: Long, onBytes: (Long) -> Unit) {
        val body = object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun contentLength() = length
            override fun isOneShot() = true
            override fun writeTo(sink: BufferedSink) = source.pumpTo(sink.outputStream(), onBytes)
        }
        http.newCall(request(url(path)).put(body).build()).execute().use { it.requireSuccess() }
    }

    override fun delete(path: String) {
        http.newCall(request(url(path)).delete().build()).execute().use { it.requireSuccess() }
    }

    override fun close() {
        http.dispatcher.executorService.shutdown()
        http.connectionPool.evictAll()
    }

    private companion object {
        const val TIMEOUT_SECONDS = 30L
        val XML = "application/xml; charset=utf-8".toMediaType()
        const val PROPFIND_BODY = """<?xml version="1.0" encoding="utf-8"?>
<d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/></d:prop></d:propfind>"""
    }
}

/** Interpreta a resposta 207 de PROPFIND; a pasta [dirUrl] é omitida e [RemoteEntry.path] fica vazio. */
internal fun parseMultistatus(xml: InputStream, dirUrl: HttpUrl): List<RemoteEntry> {
    val factory = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        isExpandEntityReferences = false
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
    }
    val document = factory.newDocumentBuilder().parse(xml)
    val responses = document.getElementsByTagNameNS("DAV:", "response")
    val dirSegments = dirUrl.pathSegments.filter { it.isNotEmpty() }

    return (0 until responses.length).mapNotNull { i ->
        val response = responses.item(i) as Element
        val href = response.davChild("href")?.textContent?.trim() ?: return@mapNotNull null
        val segments = dirUrl.resolve(href)?.pathSegments?.filter { it.isNotEmpty() } ?: return@mapNotNull null
        if (segments == dirSegments) return@mapNotNull null
        RemoteEntry(
            name = segments.lastOrNull() ?: return@mapNotNull null,
            path = "",
            isDirectory = response.davChild("collection") != null,
            size = response.davChild("getcontentlength")?.textContent?.trim()?.toLongOrNull() ?: 0L,
            lastModified = response.davChild("getlastmodified")?.textContent?.trim()?.let(::parseHttpDate) ?: 0L
        )
    }
}

private fun Element.davChild(name: String): Element? = getElementsByTagNameNS("DAV:", name).item(0) as? Element

private fun parseHttpDate(value: String): Long = runCatching {
    ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
}.getOrDefault(0L)
