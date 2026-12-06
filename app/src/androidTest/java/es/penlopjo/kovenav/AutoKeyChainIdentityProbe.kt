package es.penlopjo.kovenav

import android.content.Context
import android.security.KeyChain
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.penlopjo.kovenav.mirror.AutoKeyChainIdentity
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AutoKeyChainIdentityProbe {
    @Test
    fun selectedIdentityMatchesExpectedCertificate() {
        val expected = InstrumentationRegistry.getArguments().getString("autoClientSha256")
        assumeTrue("Provide autoClientSha256 to run this device probe", expected != null)
        require(expected!!.matches(Regex("[0-9a-fA-F]{64}"))) { "Invalid SHA-256 fingerprint" }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val alias = requireNotNull(
            context.getSharedPreferences(AUTO_IDENTITY_PREFS, Context.MODE_PRIVATE)
                .getString(AUTO_IDENTITY_ALIAS, null),
        ) { "No Android Auto identity selected" }
        AutoKeyChainIdentity.validate(context, alias)
        val chain = requireNotNull(KeyChain.getCertificateChain(context, alias)) {
            "Selected certificate chain unavailable"
        }
        require(chain.isNotEmpty()) { "Selected certificate chain is empty" }
        val actual = MessageDigest.getInstance("SHA-256").digest(chain[0].encoded)
        val expectedBytes = expected.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        assertTrue("Selected Android Auto certificate does not match", MessageDigest.isEqual(expectedBytes, actual))
        val key = requireNotNull(KeyChain.getPrivateKey(context, alias)) { "Selected private key unavailable" }
        val algorithm = when (key.algorithm.uppercase()) {
            "RSA" -> "SHA256withRSA"
            "EC" -> "SHA256withECDSA"
            else -> error("Unsupported Android Auto private key algorithm: ${key.algorithm}")
        }
        val challenge = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val signature = Signature.getInstance(algorithm).run {
            initSign(key)
            update(challenge)
            sign()
        }
        val verified = Signature.getInstance(algorithm).run {
            initVerify(chain[0].publicKey)
            update(challenge)
            verify(signature)
        }
        assertTrue("Selected private key does not match its certificate", verified)
    }
}
