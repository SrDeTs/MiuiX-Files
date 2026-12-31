package miuix.files.core.storage

import com.github.junrar.Junrar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.lingala.zip4j.ZipFile as Zip4jFile
import net.lingala.zip4j.exception.ZipException
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.CompressionLevel
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream

enum class ArchiveFormat(val label: String, val extension: String) {
    ZIP("ZIP (.zip)", "zip"),
    SEVEN_Z("7-Zip (.7z)", "7z"),
    TAR_GZ("TAR.GZ (.tar.gz)", "tar.gz")
}

enum class ArchiveCompressionLevel(val label: String) {
    STORE("Armazenar (sem compressão)"),
    FAST("Rápida"),
    NORMAL("Normal"),
    MAXIMUM("Máxima")
}

data class ArchiveEntryInfo(
    val name: String,
    val size: Long,
    val isDirectory: Boolean,
    val isEncrypted: Boolean = false
)

object ArchiveManager {

    private val SUPPORTED_EXTS = setOf("zip", "apk", "jar", "7z", "rar", "tar", "gz", "tgz", "bz2", "tbz2", "xz", "txz")

    fun isSupportedArchive(file: File): Boolean {
        val lower = file.name.lowercase()
        if (lower.endsWith(".tar.gz") || lower.endsWith(".tar.bz2") || lower.endsWith(".tar.xz")) return true
        return file.extension.lowercase() in SUPPORTED_EXTS
    }

    private fun safeResolve(targetDir: File, entryName: String): File {
        val normalized = entryName.replace('\\', '/').trimStart('/')
        val outFile = File(targetDir, normalized)
        val canonicalTarget = targetDir.canonicalPath
        val canonicalOut = outFile.canonicalPath
        if (!canonicalOut.startsWith(canonicalTarget + File.separator) && canonicalOut != canonicalTarget) {
            throw SecurityException("Entrada inválida fora do destino: $entryName")
        }
        return outFile
    }

    suspend fun isPasswordProtected(archiveFile: File): Boolean = withContext(Dispatchers.IO) {
        val lower = archiveFile.name.lowercase()
        runCatching {
            when {
                lower.endsWith(".zip") || lower.endsWith(".apk") || lower.endsWith(".jar") -> {
                    Zip4jFile(archiveFile).isEncrypted
                }
                lower.endsWith(".rar") -> {
                    com.github.junrar.Archive(archiveFile).use { it.isEncrypted }
                }
                lower.endsWith(".7z") -> {
                    try {
                        SevenZFile.builder().setFile(archiveFile).get().use { sz ->
                            val first = sz.nextEntry
                            if (first != null && !first.isDirectory) {
                                val buf = ByteArray(16)
                                sz.read(buf)
                            }
                        }
                        false
                    } catch (e: Exception) {
                        val msg = e.message.orEmpty().lowercase()
                        msg.contains("password") || msg.contains("encrypt")
                    }
                }
                else -> false
            }
        }.getOrDefault(false)
    }

    suspend fun listEntries(archiveFile: File, password: String? = null, limit: Int = 800): Result<List<ArchiveEntryInfo>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val lower = archiveFile.name.lowercase()
                val out = ArrayList<ArchiveEntryInfo>()
                when {
                    lower.endsWith(".zip") || lower.endsWith(".apk") || lower.endsWith(".jar") -> {
                        val zf = if (!password.isNullOrEmpty()) Zip4jFile(archiveFile, password.toCharArray()) else Zip4jFile(archiveFile)
                        zf.fileHeaders.take(limit).forEach { fh ->
                            out.add(
                                ArchiveEntryInfo(
                                    name = fh.fileName,
                                    size = fh.uncompressedSize.coerceAtLeast(0L),
                                    isDirectory = fh.isDirectory,
                                    isEncrypted = fh.isEncrypted
                                )
                            )
                        }
                    }
                    lower.endsWith(".7z") -> {
                        val builder = SevenZFile.builder().setFile(archiveFile)
                        if (!password.isNullOrEmpty()) builder.setPassword(password.toCharArray())
                        builder.get().use { sz ->
                            var entry = sz.nextEntry
                            while (entry != null && out.size < limit) {
                                out.add(
                                    ArchiveEntryInfo(
                                        name = entry.name,
                                        size = entry.size.coerceAtLeast(0L),
                                        isDirectory = entry.isDirectory
                                    )
                                )
                                entry = sz.nextEntry
                            }
                        }
                    }
                    lower.endsWith(".rar") -> {
                        val arch = if (!password.isNullOrEmpty()) {
                            com.github.junrar.Archive(archiveFile, password)
                        } else {
                            com.github.junrar.Archive(archiveFile)
                        }
                        arch.use { rar ->
                            rar.fileHeaders.take(limit).forEach { fh ->
                                out.add(
                                    ArchiveEntryInfo(
                                        name = fh.fileName.replace('\\', '/'),
                                        size = fh.fullUnpackSize.coerceAtLeast(0L),
                                        isDirectory = fh.isDirectory,
                                        isEncrypted = fh.isEncrypted
                                    )
                                )
                            }
                        }
                    }
                    lower.endsWith(".tar") || lower.endsWith(".tar.gz") || lower.endsWith(".tgz") ||
                        lower.endsWith(".tar.bz2") || lower.endsWith(".tbz2") ||
                        lower.endsWith(".tar.xz") || lower.endsWith(".txz") -> {
                        openTarStream(archiveFile).use { tis ->
                            var entry = tis.nextEntry
                            while (entry != null && out.size < limit) {
                                out.add(
                                    ArchiveEntryInfo(
                                        name = entry.name,
                                        size = entry.size.coerceAtLeast(0L),
                                        isDirectory = entry.isDirectory
                                    )
                                )
                                entry = tis.nextEntry
                            }
                        }
                    }
                    lower.endsWith(".gz") || lower.endsWith(".bz2") || lower.endsWith(".xz") -> {
                        val baseName = archiveFile.nameWithoutExtension
                        out.add(ArchiveEntryInfo(name = baseName, size = archiveFile.length(), isDirectory = false))
                    }
                    else -> error("Formato não suportado: ${archiveFile.extension}")
                }
                out
            }
        }

    suspend fun compress(
        sourceFiles: List<File>,
        targetFile: File,
        format: ArchiveFormat = ArchiveFormat.ZIP,
        level: ArchiveCompressionLevel = ArchiveCompressionLevel.NORMAL,
        password: String? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val totalBytes = sourceFiles.sumOf { estimateSize(it) }.coerceAtLeast(1L)
            var doneBytes = 0L
            FileOperations.transferState = FileOperations.TransferState(
                active = true,
                title = "Compactando (${targetFile.name})",
                currentFile = sourceFiles.firstOrNull()?.name ?: "",
                completedCount = 0,
                totalCount = sourceFiles.size,
                progress = 0.03f
            )

            targetFile.parentFile?.mkdirs()
            if (targetFile.exists()) targetFile.delete()

            when (format) {
                ArchiveFormat.ZIP -> {
                    val zf = if (!password.isNullOrEmpty()) {
                        Zip4jFile(targetFile, password.toCharArray())
                    } else {
                        Zip4jFile(targetFile)
                    }
                    val params = ZipParameters().apply {
                        compressionLevel = when (level) {
                            ArchiveCompressionLevel.STORE -> CompressionLevel.NO_COMPRESSION
                            ArchiveCompressionLevel.FAST -> CompressionLevel.FAST
                            ArchiveCompressionLevel.NORMAL -> CompressionLevel.NORMAL
                            ArchiveCompressionLevel.MAXIMUM -> CompressionLevel.MAXIMUM
                        }
                        if (!password.isNullOrEmpty()) {
                            isEncryptFiles = true
                            encryptionMethod = EncryptionMethod.AES
                            aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
                        }
                    }
                    sourceFiles.forEachIndexed { idx, f ->
                        FileOperations.transferState = FileOperations.transferState.copy(
                            currentFile = f.name,
                            completedCount = idx,
                            progress = ((idx + 0.2f) / sourceFiles.size.coerceAtLeast(1)).coerceIn(0.05f, 0.95f)
                        )
                        if (f.isDirectory) zf.addFolder(f, params) else zf.addFile(f, params)
                    }
                }
                ArchiveFormat.SEVEN_Z -> {
                    SevenZOutputFile(targetFile).use { szOut ->
                        fun add7z(file: File, base: String) {
                            val entryName = if (file.isDirectory) "$base/" else base
                            val entry: SevenZArchiveEntry = szOut.createArchiveEntry(file, entryName)
                            szOut.putArchiveEntry(entry)
                            if (file.isFile) {
                                val buf = ByteArray(32 * 1024)
                                FileInputStream(file).use { input ->
                                    var len: Int
                                    while (input.read(buf).also { len = it } > 0) {
                                        szOut.write(buf, 0, len)
                                        doneBytes += len
                                        FileOperations.transferState = FileOperations.transferState.copy(
                                            currentFile = file.name,
                                            progress = (doneBytes.toFloat() / totalBytes).coerceIn(0.05f, 0.98f)
                                        )
                                    }
                                }
                            }
                            szOut.closeArchiveEntry()
                            if (file.isDirectory) {
                                file.listFiles()?.forEach { child -> add7z(child, "$base/${child.name}") }
                            }
                        }
                        sourceFiles.forEachIndexed { idx, f ->
                            FileOperations.transferState = FileOperations.transferState.copy(completedCount = idx)
                            add7z(f, f.name)
                        }
                    }
                }
                ArchiveFormat.TAR_GZ -> {
                    TarArchiveOutputStream(
                        GzipCompressorOutputStream(BufferedOutputStream(FileOutputStream(targetFile)))
                    ).use { tos ->
                        tos.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                        tos.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
                        fun addTar(file: File, base: String) {
                            val entry = TarArchiveEntry(file, if (file.isDirectory) "$base/" else base)
                            tos.putArchiveEntry(entry)
                            if (file.isFile) {
                                val buf = ByteArray(32 * 1024)
                                FileInputStream(file).use { input ->
                                    var len: Int
                                    while (input.read(buf).also { len = it } > 0) {
                                        tos.write(buf, 0, len)
                                        doneBytes += len
                                        FileOperations.transferState = FileOperations.transferState.copy(
                                            currentFile = file.name,
                                            progress = (doneBytes.toFloat() / totalBytes).coerceIn(0.05f, 0.98f)
                                        )
                                    }
                                }
                            }
                            tos.closeArchiveEntry()
                            if (file.isDirectory) {
                                file.listFiles()?.forEach { child -> addTar(child, "$base/${child.name}") }
                            }
                        }
                        sourceFiles.forEachIndexed { idx, f ->
                            FileOperations.transferState = FileOperations.transferState.copy(completedCount = idx)
                            addTar(f, f.name)
                        }
                    }
                }
            }

            FileOperations.transferState = FileOperations.transferState.copy(completedCount = sourceFiles.size, progress = 1f)
            StorageManager.invalidateCaches()
            kotlinx.coroutines.delay(220)
            FileOperations.transferState = FileOperations.TransferState(active = false)
            Result.success(targetFile)
        } catch (e: Exception) {
            FileOperations.transferState = FileOperations.TransferState(active = false)
            Result.failure(e)
        }
    }

    suspend fun extract(archiveFile: File, targetDir: File, password: String? = null): Result<Int> =
        withContext(Dispatchers.IO) {
            try {
                targetDir.mkdirs()
                val lower = archiveFile.name.lowercase()
                var count = 0
                FileOperations.transferState = FileOperations.TransferState(
                    active = true,
                    title = "Extraindo (${archiveFile.name})",
                    currentFile = archiveFile.name,
                    completedCount = 0,
                    totalCount = 1,
                    progress = 0.08f
                )

                when {
                    lower.endsWith(".zip") || lower.endsWith(".apk") || lower.endsWith(".jar") -> {
                        val zf = if (!password.isNullOrEmpty()) Zip4jFile(archiveFile, password.toCharArray()) else Zip4jFile(archiveFile)
                        val headers = zf.fileHeaders
                        val total = headers.size.coerceAtLeast(1)
                        headers.forEachIndexed { idx, fh ->
                            val dest = safeResolve(targetDir, fh.fileName)
                            FileOperations.transferState = FileOperations.transferState.copy(
                                currentFile = fh.fileName.substringAfterLast('/'),
                                completedCount = idx,
                                totalCount = total,
                                progress = ((idx + 1f) / total).coerceIn(0.05f, 0.99f)
                            )
                            if (fh.isDirectory) {
                                dest.mkdirs()
                            } else {
                                dest.parentFile?.mkdirs()
                                zf.extractFile(fh, targetDir.absolutePath)
                                count++
                            }
                        }
                    }
                    lower.endsWith(".7z") -> {
                        val builder = SevenZFile.builder().setFile(archiveFile)
                        if (!password.isNullOrEmpty()) builder.setPassword(password.toCharArray())
                        builder.get().use { sz ->
                            val buf = ByteArray(32 * 1024)
                            var entry = sz.nextEntry
                            while (entry != null) {
                                val dest = safeResolve(targetDir, entry.name)
                                FileOperations.transferState = FileOperations.transferState.copy(
                                    currentFile = entry.name.substringAfterLast('/'),
                                    completedCount = count,
                                    progress = 0.5f
                                )
                                if (entry.isDirectory) {
                                    dest.mkdirs()
                                } else {
                                    dest.parentFile?.mkdirs()
                                    FileOutputStream(dest).use { fos ->
                                        var len: Int
                                        while (sz.read(buf).also { len = it } > 0) {
                                            fos.write(buf, 0, len)
                                        }
                                    }
                                    count++
                                }
                                entry = sz.nextEntry
                            }
                        }
                    }
                    lower.endsWith(".rar") -> {
                        val extracted = if (!password.isNullOrEmpty()) {
                            Junrar.extract(archiveFile, targetDir, password)
                        } else {
                            Junrar.extract(archiveFile, targetDir)
                        }
                        count = extracted.size
                    }
                    lower.endsWith(".tar") || lower.endsWith(".tar.gz") || lower.endsWith(".tgz") ||
                        lower.endsWith(".tar.bz2") || lower.endsWith(".tbz2") ||
                        lower.endsWith(".tar.xz") || lower.endsWith(".txz") -> {
                        openTarStream(archiveFile).use { tis ->
                            val buf = ByteArray(32 * 1024)
                            var entry = tis.nextEntry
                            while (entry != null) {
                                val dest = safeResolve(targetDir, entry.name)
                                FileOperations.transferState = FileOperations.transferState.copy(
                                    currentFile = entry.name.substringAfterLast('/'),
                                    completedCount = count,
                                    progress = 0.5f
                                )
                                if (entry.isDirectory) {
                                    dest.mkdirs()
                                } else {
                                    dest.parentFile?.mkdirs()
                                    FileOutputStream(dest).use { fos ->
                                        var len: Int
                                        while (tis.read(buf).also { len = it } > 0) {
                                            fos.write(buf, 0, len)
                                        }
                                    }
                                    count++
                                }
                                entry = tis.nextEntry
                            }
                        }
                    }
                    lower.endsWith(".gz") || lower.endsWith(".bz2") || lower.endsWith(".xz") -> {
                        val outFile = safeResolve(targetDir, archiveFile.nameWithoutExtension)
                        val compressedStream: InputStream = when {
                            lower.endsWith(".gz") -> GzipCompressorInputStream(BufferedInputStream(FileInputStream(archiveFile)))
                            lower.endsWith(".bz2") -> BZip2CompressorInputStream(BufferedInputStream(FileInputStream(archiveFile)))
                            else -> XZCompressorInputStream(BufferedInputStream(FileInputStream(archiveFile)))
                        }
                        compressedStream.use { input ->
                            FileOutputStream(outFile).use { output -> input.copyTo(output) }
                        }
                        count = 1
                    }
                    else -> error("Formato não suportado: ${archiveFile.extension}")
                }

                StorageManager.invalidateCaches()
                FileOperations.transferState = FileOperations.transferState.copy(progress = 1f)
                kotlinx.coroutines.delay(220)
                FileOperations.transferState = FileOperations.TransferState(active = false)
                Result.success(count)
            } catch (e: ZipException) {
                FileOperations.transferState = FileOperations.TransferState(active = false)
                Result.failure(e)
            } catch (e: Exception) {
                FileOperations.transferState = FileOperations.TransferState(active = false)
                Result.failure(e)
            }
        }

    private fun openTarStream(file: File): TarArchiveInputStream {
        val lower = file.name.lowercase()
        val raw = BufferedInputStream(FileInputStream(file))
        val inner: InputStream = when {
            lower.endsWith(".tar.gz") || lower.endsWith(".tgz") -> GzipCompressorInputStream(raw)
            lower.endsWith(".tar.bz2") || lower.endsWith(".tbz2") -> BZip2CompressorInputStream(raw)
            lower.endsWith(".tar.xz") || lower.endsWith(".txz") -> XZCompressorInputStream(raw)
            else -> raw
        }
        return TarArchiveInputStream(inner)
    }

    private fun estimateSize(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.listFiles()?.sumOf { estimateSize(it) } ?: 0L
    }
}
