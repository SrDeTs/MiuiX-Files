package miuix.files.core.storage

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Criptografia de arquivos 1:1 estilo ES File Explorer (.eslock) usando AES-256-GCM + PBKDF2-HMAC-SHA256.
 * Formato binário: [MAGIC 4B "ESLK"][VERSION 1B = 1][SALT 16B][IV 12B][CIPHERTEXT + 16B GCM TAG]
 */
object FileCryptoManager {
    private val MAGIC = byteArrayOf('E'.code.toByte(), 'S'.code.toByte(), 'L'.code.toByte(), 'K'.code.toByte())
    private const val VERSION: Byte = 1
    private const val SALT_LEN = 16
    private const val IV_LEN = 12
    private const val ITERATIONS = 30_000
    const val EXT = "eslock"

    fun isEncrypted(file: File): Boolean = file.isFile && file.extension.equals(EXT, ignoreCase = true)

    private fun deriveKey(password: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 256)
        val keyBytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return SecretKeySpec(keyBytes, "AES")
    }

    suspend fun encryptFile(source: File, password: String, deleteOriginal: Boolean = true): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(source.isFile && source.exists()) { "Arquivo de origem inválido" }
                require(password.isNotEmpty()) { "Informe uma senha" }

                val target = File(source.parentFile, "${source.name}.$EXT")
                val rng = SecureRandom()
                val salt = ByteArray(SALT_LEN).also(rng::nextBytes)
                val iv = ByteArray(IV_LEN).also(rng::nextBytes)
                val key = deriveKey(password, salt)

                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))

                DataOutputStream(BufferedOutputStream(FileOutputStream(target))).use { out ->
                    out.write(MAGIC)
                    out.writeByte(VERSION.toInt())
                    out.write(salt)
                    out.write(iv)
                    out.flush()
                    CipherOutputStream(out, cipher).use { cos ->
                        BufferedInputStream(FileInputStream(source)).use { input ->
                            val buf = ByteArray(32 * 1024)
                            var len: Int
                            while (input.read(buf).also { len = it } > 0) {
                                cos.write(buf, 0, len)
                            }
                        }
                    }
                }
                if (deleteOriginal) source.delete()
                StorageManager.invalidateCaches()
                target
            }
        }

    suspend fun decryptFile(source: File, password: String, deleteEncrypted: Boolean = true): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(source.isFile && source.exists()) { "Arquivo criptografado não encontrado" }
                require(password.isNotEmpty()) { "Informe a senha" }

                val outName = if (source.name.endsWith(".$EXT", ignoreCase = true)) {
                    source.name.dropLast(EXT.length + 1)
                } else {
                    "${source.name}.dec"
                }
                val tempOut = File(source.parentFile, "$outName.tmp_dec")
                val finalOut = File(source.parentFile, outName)

                try {
                    DataInputStream(BufferedInputStream(FileInputStream(source))).use { dis ->
                        val magic = ByteArray(4)
                        dis.readFully(magic)
                        require(magic.contentEquals(MAGIC)) { "Arquivo .eslock inválido ou corrompido" }
                        val ver = dis.readByte()
                        require(ver == VERSION) { "Versão não suportada: $ver" }
                        val salt = ByteArray(SALT_LEN).also { dis.readFully(it) }
                        val iv = ByteArray(IV_LEN).also { dis.readFully(it) }
                        val key = deriveKey(password, salt)

                        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))

                        CipherInputStream(dis, cipher).use { cis ->
                            BufferedOutputStream(FileOutputStream(tempOut)).use { fos ->
                                val buf = ByteArray(32 * 1024)
                                var len: Int
                                while (cis.read(buf).also { len = it } > 0) {
                                    fos.write(buf, 0, len)
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    tempOut.delete()
                    throw IllegalArgumentException("Senha incorreta ou arquivo corrompido", e)
                }

                if (finalOut.exists()) finalOut.delete()
                if (!tempOut.renameTo(finalOut)) {
                    tempOut.copyTo(finalOut, overwrite = true)
                    tempOut.delete()
                }
                if (deleteEncrypted) source.delete()
                StorageManager.invalidateCaches()
                finalOut
            }
        }
}
