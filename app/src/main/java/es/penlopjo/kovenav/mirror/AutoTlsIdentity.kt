package es.penlopjo.kovenav.mirror

import java.io.InputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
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
        return SSLContext.getInstance("TLS").apply {
            init(manager.keyManagers, arrayOf(PinnedServerTrust(serverLeaf)), null)
        }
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
