package com.goreecloud.appstore.trust

import dev.sigstore.tuf.encryption.Verifier
import dev.sigstore.tuf.model.Key
import java.security.AlgorithmParameters
import java.security.InvalidKeyException
import java.security.KeyFactory
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.InvalidKeySpecException
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

private const val SCHEME = "ecdsa-sha2-nistp256"
private const val BEGIN = "-----BEGIN PUBLIC KEY-----"
private const val END = "-----END PUBLIC KEY-----"

/**
 * Checks signatures with Android's own cryptography.
 *
 * The library would use Bouncy Castle under the name BC. Android has a smaller one with that name,
 * so the library's can't take its place. Only ECDSA with P-256 is accepted. Other keys count as no
 * signature, so a catalog that needs them is refused.
 */
internal fun phoneVerifier(key: Key): Verifier {
    val type = key.keyType
    if (key.scheme != SCHEME || (type != "ecdsa" && type != SCHEME)) {
        throw InvalidKeyException("unsupported kind of key")
    }
    val publicKey = readP256(key.keyVal["public"] ?: throw InvalidKeyException("no public key"))
    return Verifier { artifact, signature ->
        Signature.getInstance("SHA256withECDSA").run {
            initVerify(publicKey)
            update(artifact)
            verify(signature)
        }
    }
}

private fun readP256(pem: String): ECPublicKey {
    val text = pem.trim()
    if (!text.startsWith(BEGIN) || !text.endsWith(END)) throw InvalidKeyException("not a public key")
    val key = try {
        val der = Base64.getMimeDecoder().decode(text.removePrefix(BEGIN).removeSuffix(END).trim())
        KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(der)) as? ECPublicKey
    } catch (e: IllegalArgumentException) {
        throw InvalidKeyException("not a public key", e)
    } catch (e: InvalidKeySpecException) {
        throw InvalidKeyException("not a public key", e)
    } ?: throw InvalidKeyException("not an EC key")
    val p256 = AlgorithmParameters.getInstance("EC")
        .apply { init(ECGenParameterSpec("secp256r1")) }
        .getParameterSpec(ECParameterSpec::class.java)
    val given = key.params
    val same = given.curve == p256.curve && given.generator == p256.generator &&
        given.order == p256.order && given.cofactor == p256.cofactor
    if (!same) throw InvalidKeyException("not a P-256 key")
    return key
}
