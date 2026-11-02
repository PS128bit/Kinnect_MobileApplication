package com.teamsupernova.i230853_i230707

import android.util.Base64
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.util.zip.Deflater
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/*
  Makes an Agora RTC token ("007…", AccessToken2) for one call channel from the App ID and App Certificate,
  the same way Agora's own token builder does, so a call can join a project that has a certificate.
  The token lets the holder join that one channel and send audio, video and data, for an hour.
 */
object AgoraToken {

    private const val VERSION = "007"
    private const val SERVICE_RTC: Short = 1
    // Join channel, publish audio, publish video, publish data
    private val PRIVILEGES = shortArrayOf(1, 2, 3, 4)

    fun build(appId: String, certificate: String, channel: String, uid: Int, validSeconds: Int = 3600): String {
        val issuedAt = (System.currentTimeMillis() / 1000).toInt()
        val salt = SecureRandom().nextInt(99_999_999) + 1

        // The RTC service: its privileges (each valid for validSeconds), the channel and the user
        val service = Bytes()
            .short(SERVICE_RTC)
            .short(PRIVILEGES.size.toShort())
        for (privilege in PRIVILEGES) service.short(privilege).int(validSeconds)
        service.string(channel).string(if (uid == 0) "" else uid.toString())

        val body = Bytes()
            .string(appId)
            .int(issuedAt)
            .int(validSeconds)
            .int(salt)
            .short(1)               // one service
            .raw(service.toByteArray())
            .toByteArray()

        // Signing key: certificate → HMAC with the issue time → HMAC with the salt
        var signingKey = hmac(Bytes().int(issuedAt).toByteArray(), certificate.toByteArray())
        signingKey = hmac(Bytes().int(salt).toByteArray(), signingKey)
        val signature = hmac(signingKey, body)

        val content = Bytes().bytes(signature).raw(body).toByteArray()
        return VERSION + Base64.encodeToString(deflate(content), Base64.NO_WRAP)
    }

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    // zlib compression (java.util.zip.Deflater with its default settings)
    private fun deflate(data: ByteArray): ByteArray {
        val deflater = Deflater()
        deflater.setInput(data)
        deflater.finish()
        val out = ByteArrayOutputStream(data.size)
        val buffer = ByteArray(1024)
        while (!deflater.finished()) {
            val count = deflater.deflate(buffer)
            out.write(buffer, 0, count)
        }
        deflater.end()
        return out.toByteArray()
    }

    // Little-endian writer: numbers low byte first, byte arrays / text with a 2-byte length in front
    private class Bytes {
        private val out = ByteArrayOutputStream()

        fun short(value: Short): Bytes {
            out.write(value.toInt() and 0xFF)
            out.write((value.toInt() shr 8) and 0xFF)
            return this
        }

        fun int(value: Int): Bytes {
            out.write(value and 0xFF)
            out.write((value shr 8) and 0xFF)
            out.write((value shr 16) and 0xFF)
            out.write((value shr 24) and 0xFF)
            return this
        }

        fun bytes(value: ByteArray): Bytes {
            short(value.size.toShort())
            out.write(value)
            return this
        }

        fun string(value: String): Bytes = bytes(value.toByteArray())

        fun raw(value: ByteArray): Bytes {
            out.write(value)
            return this
        }

        fun toByteArray(): ByteArray = out.toByteArray()
    }
}
