package miuix.files.core.net

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** AES-GCM com chave presa ao Android Keystore: as preferências só guardam o texto cifrado. */
internal object CredentialVault {
    private const val KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "miuix_files_credentials"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(cipher.iv + cipher.doFinal(plain.toByteArray()), Base64.NO_WRAP)
    }

    /** Null se a chave foi perdida ou o dado foi alterado. */
    fun decrypt(encoded: String): String? = runCatching {
        val data = Base64.decode(encoded, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, data, 0, IV_BYTES))
        }
        String(cipher.doFinal(data, IV_BYTES, data.size - IV_BYTES))
    }.getOrNull()
}

/**
 * Conexões salvas, em arquivo próprio: ficam fora do backup de configurações
 * e de "Restaurar padrões", e as senhas passam sempre pelo [CredentialVault].
 */
object ConnectionStore {
    private const val PREFS = "miuix_files_network"
    private const val KEY_CONNECTIONS = "connections"
    private const val SECRET_PREFIX = "secret_"
    private const val FTP_SERVER_SECRET = "ftp_server"

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun list(context: Context): List<RemoteConnection> {
        val raw = prefs(context).getString(KEY_CONNECTIONS, null) ?: return emptyList()
        val array = JSONArray(raw)
        return (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            RemoteConnection(
                id = o.getString("id"),
                name = o.getString("name"),
                protocol = RemoteProtocol.valueOf(o.getString("protocol")),
                host = o.getString("host"),
                port = o.getInt("port"),
                path = o.getString("path"),
                username = o.getString("username")
            )
        }.sortedBy { it.name.lowercase() }
    }

    fun get(context: Context, id: String): RemoteConnection? = list(context).firstOrNull { it.id == id }

    /** Com [password] nulo, mantém a senha salva. */
    fun save(context: Context, connection: RemoteConnection, password: String?) {
        val edit = prefs(context).edit()
            .putString(KEY_CONNECTIONS, encode(list(context).filter { it.id != connection.id } + connection))
        if (password != null) edit.putSecret(SECRET_PREFIX + connection.id, password)
        edit.apply()
    }

    fun delete(context: Context, id: String) {
        prefs(context).edit()
            .putString(KEY_CONNECTIONS, encode(list(context).filter { it.id != id }))
            .remove(SECRET_PREFIX + id)
            .apply()
    }

    private fun encode(connections: List<RemoteConnection>): String {
        val array = JSONArray()
        connections.forEach {
            array.put(
                JSONObject()
                    .put("id", it.id)
                    .put("name", it.name)
                    .put("protocol", it.protocol.name)
                    .put("host", it.host)
                    .put("port", it.port)
                    .put("path", it.path)
                    .put("username", it.username)
            )
        }
        return array.toString()
    }

    fun password(context: Context, id: String): String = secret(context, SECRET_PREFIX + id)

    fun ftpServerPassword(context: Context): String = secret(context, FTP_SERVER_SECRET)

    fun setFtpServerPassword(context: Context, password: String) {
        prefs(context).edit().putSecret(FTP_SERVER_SECRET, password).apply()
    }

    private fun secret(context: Context, key: String): String =
        prefs(context).getString(key, null)?.let(CredentialVault::decrypt).orEmpty()

    private fun SharedPreferences.Editor.putSecret(key: String, value: String): SharedPreferences.Editor =
        if (value.isEmpty()) remove(key) else putString(key, CredentialVault.encrypt(value))
}
