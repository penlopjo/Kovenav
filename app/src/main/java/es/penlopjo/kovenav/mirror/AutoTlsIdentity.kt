package es.penlopjo.kovenav.mirror

import java.io.InputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.net.Socket
import java.security.Principal
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLContext
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager

/** The pinned leaf must be obtained and authenticated independently of the connection. */
internal object AutoTlsIdentity {
    fun create(identity: InputStream, password: CharArray, serverLeaf: X509Certificate): SSLContext {
        val keys = KeyStore.getInstance("PKCS12")
        keys.load(identity, password)
        val aliases = keys.aliases().toList().filter { keys.isKeyEntry(it) }
        require(aliases.size == 1) { "Android Auto identity must contain exactly one private key" }
        val alias = aliases.single()
        require(keys.getKey(alias, password) is PrivateKey) { "Android Auto identity has no private key" }
        require(!keys.getCertificateChain(alias).isNullOrEmpty()) { "Android Auto identity has no certificate chain" }
        val manager = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        manager.init(keys, password)
        return createContext(manager.keyManagers, serverLeaf)
    }

    fun create(key: PrivateKey, chain: Array<X509Certificate>, serverLeaf: X509Certificate): SSLContext {
        require(chain.isNotEmpty()) { "Android Auto identity has no certificate chain" }
        return createContext(arrayOf(AutoClientKeyManager(key, chain)), serverLeaf)
    }

    private fun createContext(
        managers: Array<out javax.net.ssl.KeyManager>,
        serverLeaf: X509Certificate,
    ): SSLContext {
        return SSLContext.getInstance("TLS").apply {
            init(managers, arrayOf(PinnedServerTrust(serverLeaf)), null)
        }
    }
}

internal class AutoClientKeyManager(
    private val key: PrivateKey,
    chain: Array<X509Certificate>,
) : X509ExtendedKeyManager() {
    private val chain = chain.clone()

    init {
        require(this.chain.isNotEmpty()) { "Android Auto identity has no certificate chain" }
        require(key.algorithm.equals(this.chain[0].publicKey.algorithm, ignoreCase = true)) {
            "Android Auto identity key algorithm does not match its certificate"
        }
    }

    override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? {
        if (keyType == null || !keyType.substringBefore('_').equals(key.algorithm, ignoreCase = true)) return null
        if (!issuers.isNullOrEmpty() &&
            chain.none { it.issuerX500Principal in issuers || it.subjectX500Principal in issuers }
        ) return null
        return arrayOf(ALIAS)
    }

    override fun chooseClientAlias(
        keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?,
    ): String? = keyType?.firstNotNullOfOrNull { getClientAliases(it, issuers)?.firstOrNull() }

    override fun chooseEngineClientAlias(
        keyType: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?,
    ): String? = chooseClientAlias(keyType, issuers, null)

    override fun getCertificateChain(alias: String?): Array<X509Certificate>? =
        if (alias == ALIAS) chain.clone() else null

    override fun getPrivateKey(alias: String?): PrivateKey? = if (alias == ALIAS) key else null
    override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null
    override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?): String? = null

    private companion object {
        const val ALIAS = "android-auto-client"
    }
}

private class PinnedServerTrust(serverLeaf: X509Certificate) : X509TrustManager {
    private val expected = MessageDigest.getInstance("SHA-256").digest(serverLeaf.encoded)

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        if (chain.isNullOrEmpty() || authType.isNullOrBlank()) {
            throw CertificateException("Android Auto server certificate missing")
        }
        val leaf = chain[0]
        val actual = MessageDigest.getInstance("SHA-256").digest(leaf.encoded)
        if (!MessageDigest.isEqual(expected, actual)) {
            throw CertificateException("Android Auto server certificate does not match the configured pin")
        }
        leaf.checkValidity()
        val usages = leaf.extendedKeyUsage
        if (usages != null && "1.3.6.1.5.5.7.3.1" !in usages && "2.5.29.37.0" !in usages) {
            throw CertificateException("Android Auto certificate is not valid for server authentication")
        }
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        throw CertificateException("Android Auto client trust is not supported")
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}
