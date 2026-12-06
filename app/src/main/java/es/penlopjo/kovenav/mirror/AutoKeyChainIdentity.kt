package es.penlopjo.kovenav.mirror

import android.content.Context
import android.os.Looper
import android.security.KeyChain
import java.security.KeyStoreException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext

/** Call off the main thread after the user grants access with KeyChain.choosePrivateKeyAlias. */
internal object AutoKeyChainIdentity {
    fun create(context: Context, alias: String, trustedServer: X509Certificate): SSLContext {
        check(Looper.myLooper() != Looper.getMainLooper()) { "Android KeyChain access must not block the main thread" }
        require(alias.isNotBlank()) { "Android Auto KeyChain alias is empty" }
        val key = KeyChain.getPrivateKey(context, alias)
            ?: throw KeyStoreException("Android Auto KeyChain key unavailable or access denied")
        val chain = KeyChain.getCertificateChain(context, alias)
            ?: throw KeyStoreException("Android Auto KeyChain certificate chain unavailable or access denied")
        if (chain.isEmpty()) throw KeyStoreException("Android Auto KeyChain certificate chain is empty")
        return AutoTlsIdentity.create(key, chain, trustedServer)
    }
}
