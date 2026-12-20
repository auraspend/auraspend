package com.awbuilds.auraspend.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Locks the envelope contract: round-trips, fail-closed decryption, legacy
 * detection, and the "nothing is stored" property that the design rests on.
 *
 * A low iteration count keeps the suite fast — one test pins the production
 * default so a silent change to it still shows up here.
 */
class BackupCryptoTest {

    private val payload = """{"version":4,"transactions":[{"id":"tx-1","amount":149.0}]}"""
    private val password = "correct horse battery staple"

    // A deliberately cheap cost for everything except the default-pin test.
    private val testIterations = 1_000

    @Test
    fun `round trip returns the original payload`() {
        val envelope = BackupCrypto.encrypt(payload, password, testIterations)
        assertNotNull(envelope)
        assertEquals(payload, BackupCrypto.decrypt(envelope!!, password))
    }

    @Test
    fun `encryption marks the envelope so restore can detect it`() {
        val envelope = BackupCrypto.encrypt(payload, password, testIterations)!!
        assertTrue(BackupCrypto.isEncrypted(envelope))
        // The legacy payload is still recognised as plaintext, which is what
        // makes backups made before this code existed restorable.
        assertFalse(BackupCrypto.isEncrypted(payload))
        assertFalse(BackupCrypto.isEncrypted("not json at all"))
    }

    @Test
    fun `wrong password fails closed with null`() {
        val envelope = BackupCrypto.encrypt(payload, password, testIterations)!!
        assertNull(BackupCrypto.decrypt(envelope, "wrong password entirely"))
    }

    @Test
    fun `tampered ciphertext fails closed with null`() {
        val envelope = BackupCrypto.encrypt(payload, password, testIterations)!!
        // Flip one byte inside the base64 data field: GCM's tag covers every
        // bit of it, so decryption must fail rather than return partial JSON.
        val json = org.json.JSONObject(envelope)
        val data = java.util.Base64.getDecoder().decode(json.getString("data"))
        data[0] = (data[0].toInt() xor 0x01).toByte()
        json.put("data", java.util.Base64.getEncoder().encodeToString(data))
        assertNull(BackupCrypto.decrypt(json.toString(), password))
    }

    @Test
    fun `each encryption uses a fresh salt and iv`() {
        val first = BackupCrypto.encrypt(payload, password, testIterations)!!
        val second = BackupCrypto.encrypt(payload, password, testIterations)!!
        assertNotEquals("same plaintext must not produce the same envelope", first, second)
        // Both still open with the same password — freshness is per-envelope,
        // not per-session.
        assertEquals(payload, BackupCrypto.decrypt(first, password))
        assertEquals(payload, BackupCrypto.decrypt(second, password))
    }

    @Test
    fun `short passwords are refused at encryption`() {
        assertNull(BackupCrypto.encrypt(payload, "short", testIterations))
        assertFalse(BackupCrypto.isAcceptablePassword("short"))
        assertTrue(BackupCrypto.isAcceptablePassword(password))
    }

    @Test
    fun `decrypt refuses a payload that is not an envelope`() {
        // A plaintext backup must not be "decrypted": the caller branches on
        // isEncrypted first, but decrypt itself must not mangle a legacy file
        // if that branch is ever bypassed.
        assertNull(BackupCrypto.decrypt(payload, password))
    }

    @Test
    fun `production default iteration count is the OWASP figure`() {
        // A change here orphans nothing (the count travels in the envelope)
        // but it is a security-relevant constant: make it a conscious edit.
        assertEquals(600_000, BackupCrypto.DEFAULT_ITERATIONS)
    }

    @Test
    fun `envelope carries its own kdf parameters`() {
        val envelope = BackupCrypto.encrypt(payload, password, testIterations)!!
        // Self-description: a decryptor on another device can derive the same
        // key without asking us what we used.
        assertTrue(envelope.contains("\"iterations\":$testIterations"))
        assertTrue(envelope.contains("PBKDF2WithHmacSHA256"))
        assertTrue(envelope.contains("auraspend-encrypted-backup"))
    }
}
