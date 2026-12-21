package com.mugiverse.community.keys

/**
 * Per-profile device keys. The private keys never leave the phone's secure hardware
 * (Android Keystore); the server only ever sees the public key and signatures.
 */
interface CommunityKeys {
    /** X.509 SubjectPublicKeyInfo of this profile's sign-in key, base64. Created on first use. */
    suspend fun publicKey(): String

    /** ECDSA P-256 / SHA-256 signature over a server challenge message, base64 (DER). */
    suspend fun sign(message: String): String

    /** Forgets this profile's sign-in key (after account deletion, or before recovery on a new key). */
    suspend fun reset()

    /**
     * Passkeys for the owner and moderators (Android Credential Manager). The server verifies
     * every passkey signature; a local screen-lock prompt alone never authorizes anything.
     * Null where passkeys aren't available (moderation then stays unavailable on this phone).
     */
    val passkeys: Passkeys?
}

/** Standard WebAuthn JSON in, standard WebAuthn JSON out. Returns null if the person cancels. */
interface Passkeys {
    /** Creates a passkey from server-provided creation options (navigator.credentials.create format). */
    suspend fun create(requestJson: String): String?

    /** Signs in with a passkey from server-provided request options (navigator.credentials.get format). */
    suspend fun get(requestJson: String): String?
}

/** Created by the platform (see androidMain AndroidCommunityKeys). */
fun interface CommunityKeysFactory {
    fun forProfile(profileKey: String): CommunityKeys
}
