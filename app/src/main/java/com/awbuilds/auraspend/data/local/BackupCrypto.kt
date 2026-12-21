package com.awbuilds.auraspend.data.local

import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password-based encryption for the Drive backup payload.
 *
 * Why this exists: the backup file that lands in the user's Drive was plain
 * JSON — every transaction, budget and masked bank message readable by
 * anyone who could open that Drive (handoff 0025 flagged it, ROADMAP carried
 * it as an open idea). This wraps the serializer's output so the *file* is
 * ciphertext; [BackupSerializer] and [BackupRestoreManager] never see a
 * change, because encryption happens around them, not inside them.
 *
 * The format is a small JSON envelope rather than bare ciphertext so three
 * things stay true without a second channel:
 *
 * 1. **Detection.** [isEncrypted] reads one field, so restore can tell a new
 *    payload from a legacy plaintext one and prompt for a password only when
 *    it must — backups made before this code existed still restore.
 * 2. **Self-description.** The KDF, iteration count and IV travel with the
 *    ciphertext, so a later cost tweak does not orphan files already written.
 * 3. **Honest mime.** The file stays `application/json`, which is what
 *    DriveSyncManager uploads and what the user sees.
 *
 * Design constraints, all deliberate:
 *
 * - **Nothing is stored.** The password exists only in the call frame. A
 *   stored key would put the secret next to the thing it protects, which is
 *   the same mistake as an unencrypted file with better optics. The cost is
 *   that the user types the password at backup and at restore, and that a
 *   forgotten password means a lost backup — the dialog says so.
 * - **AEAD, not a bare cipher.** AES-GCM authenticates: a wrong password or
 *   a flipped byte fails closed with null instead of returning garbage that
 *   would reach the deserializer as a half-parsed object.
 * - **Random salt and IV per encryption.** Two backups of the same data do
 *   not produce the same bytes, and IV reuse never happens by construction.
 */
object BackupCrypto {

    /** Marker field: presence means "ciphertext, ask for a password". */
    private const val KEY_FORMAT = "format"
    private const val KEY_VERSION = "version"
    private const val KEY_KDF = "kdf"
    private const val KEY_ITERATIONS = "iterations"
    private const val KEY_SALT = "salt"
    private const val KEY_IV = "iv"
    private const val KEY_DATA = "data"

    private const val FORMAT_VALUE = "auraspend-encrypted-backup"
    private const val ENVELOPE_VERSION = 1
    private const val KDF_NAME = "PBKDF2WithHmacSHA256"

    /**
     * OWASP's 2023 figure for PBKDF2-HMAC-SHA256. ~0.5–1.5s on a mid-range
     * phone, which is acceptable for a manual, rare, already-busy action
     * (the Drive row shows a spinner), and cheap enough that the JVM test
     * suite does not feel it.
     */
    const val DEFAULT_ITERATIONS = 600_000

    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val KEY_BITS = 256
    private const val GCM_TAG_BITS = 128
    private const val MIN_PASSWORD_LENGTH = 8

    private val secureRandom = SecureRandom()

    /** True when [payload] is one of our envelopes, not a legacy plaintext backup. */
    fun isEncrypted(payload: String): Boolean = try {
        JSONObject(payload).optString(KEY_FORMAT) == FORMAT_VALUE
    } catch (e: Exception) {
        // Not JSON at all: certainly not an envelope. Fail to "not encrypted"
        // so the caller reports the normal deserialization failure rather than
        // a password prompt for a file that has no password.
        false
    }

    /**
     * Whether [password] is usable for a new backup: present and long enough
     * to be worth deriving a key from. Short passwords are refused at the
     * dialog, not here — [encrypt] trusts its caller, this exists so the UI
     * and the crypto agree on the rule in one place.
     */
    fun isAcceptablePassword(password: String): Boolean =
        password.length >= MIN_PASSWORD_LENGTH

    /**
     * @return the encrypted envelope for [plaintext], or null when
     *   [password] is unusable. Never throws for a bad password — there is
     *   no such thing at encryption time, only at decryption.
     */
    fun encrypt(plaintext: String, password: String, iterations: Int = DEFAULT_ITERATIONS): String? {
        if (!isAcceptablePassword(password)) return null
        return try {
            val salt = ByteArray(SALT_BYTES).also(secureRandom::nextBytes)
            val iv = ByteArray(IV_BYTES).also(secureRandom::nextBytes)
            val key = deriveKey(password, salt, iterations)

            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))

            JSONObject().apply {
                put(KEY_FORMAT, FORMAT_VALUE)
                put(KEY_VERSION, ENVELOPE_VERSION)
                put(KEY_KDF, KDF_NAME)
                put(KEY_ITERATIONS, iterations)
                put(KEY_SALT, Base64.getEncoder().encodeToString(salt))
                put(KEY_IV, Base64.getEncoder().encodeToString(iv))
                put(KEY_DATA, Base64.getEncoder().encodeToString(ciphertext))
            }.toString()
        } catch (e: Exception) {
            // A JVM without the algorithm, a provider hiccup: the caller
            // reports "backup failed". Never upload a half-made envelope.
            null
        }
    }

    /**
     * @return the original payload, or null when the password is wrong or
     *   the envelope was tampered with — GCM's tag covers both, and both
     *   must fail closed. A null here is never distinguished between at the
     *   call site: "could not open this backup" is the whole message.
     */
    fun decrypt(envelope: String, password: String): String? {
        return try {
            val json = JSONObject(envelope)
            if (json.optString(KEY_FORMAT) != FORMAT_VALUE) return null
            if (json.optInt(KEY_VERSION, -1) != ENVELOPE_VERSION) return null

            val iterations = json.optInt(KEY_ITERATIONS, 0)
            if (iterations <= 0) return null

            val salt = Base64.getDecoder().decode(json.getString(KEY_SALT))
            val iv = Base64.getDecoder().decode(json.getString(KEY_IV))
            val ciphertext = Base64.getDecoder().decode(json.getString(KEY_DATA))

            val key = deriveKey(password, salt, iterations)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (e: Exception) {
            // Wrong password (AEADBadTagException), truncated Base64, a
            // missing field, an unknown version — all one outcome: null.
            null
        }
    }

    private fun deriveKey(password: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance(KDF_NAME)
            SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
        } finally {
            // PBEKeySpec keeps a copy of the password chars; zero what we can.
            spec.clearPassword()
        }
    }
}
