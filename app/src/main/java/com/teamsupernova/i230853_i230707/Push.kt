package com.teamsupernova.i230853_i230707

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.util.Base64
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.ValueEventListener
import com.google.firebase.messaging.FirebaseMessaging
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.util.concurrent.Executors

/*
  Push notifications with Firebase Cloud Messaging (HTTP v1), sent straight from the app.
  The app signs in to Google with the service-account key in assets/fcm_service_account.json (kept out of git),
  gets an access token, and posts the notification to the other person's device token (users/{uid}/fcmToken).
 */
object Push {

    const val CHANNEL_MESSAGES = "messages"
    // Data keys of a push
    const val KEY_TYPE = "type"
    const val KEY_FROM = "fromUid"
    const val KEY_TITLE = "title"
    const val KEY_BODY = "body"
    const val TYPE_MESSAGE = "message"

    private const val TAG = "Push"
    private const val KEY_FILE = "fcm_service_account.json"
    private const val SCOPE = "https://www.googleapis.com/auth/firebase.messaging"
    private const val TOKEN_URL = "https://oauth2.googleapis.com/token"

    private val network = Executors.newSingleThreadExecutor()
    private var accessToken: String? = null
    private var accessTokenExpires = 0L

    // The "Messages" notification channel (Android 8+ needs one before showing notifications)
    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_MESSAGES, context.getString(R.string.push_channel_messages), NotificationManager.IMPORTANCE_HIGH
        )
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    // Saves this phone's FCM token on your user, so others can reach you
    fun saveToken(token: String? = null) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        if (token != null) {
            Session.usersRef().child(uid).child("fcmToken").setValue(token)
            return
        }
        FirebaseMessaging.getInstance().token.addOnSuccessListener { saveToken(it) }
    }

    // A new chat message: "Aisha Khan" / "See you at 8"
    fun newMessage(context: Context, from: String, to: String, body: String) {
        send(context, from, to, mapOf(KEY_TYPE to TYPE_MESSAGE), body)
    }

    // Looks up your name and their token, then sends on a background thread
    fun send(context: Context, from: String, to: String, data: Map<String, String>, body: String) {
        val app = context.applicationContext
        Session.usersRef().child(to).child("fcmToken").addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(tokenSnapshot: DataSnapshot) {
                val deviceToken = tokenSnapshot.getValue(String::class.java) ?: return
                Session.usersRef().child(from).addListenerForSingleValueEvent(object : ValueEventListener {
                    override fun onDataChange(me: DataSnapshot) {
                        val payload = data + mapOf(
                            KEY_FROM to from,
                            KEY_TITLE to Session.displayName(me),
                            KEY_BODY to body
                        )
                        network.execute { post(app, deviceToken, payload) }
                    }

                    override fun onCancelled(error: DatabaseError) {}
                })
            }

            override fun onCancelled(error: DatabaseError) {}
        })
    }

    // POST /v1/projects/{project}/messages:send — a data message, so the app always builds the notification itself
    private fun post(context: Context, deviceToken: String, data: Map<String, String>) {
        try {
            val key = serviceAccount(context) ?: return
            val token = accessToken(key) ?: return
            val message = JSONObject()
                .put("token", deviceToken)
                .put("data", JSONObject(data))
                .put("android", JSONObject().put("priority", "high"))
            val body = JSONObject().put("message", message).toString()

            val url = URL("https://fcm.googleapis.com/v1/projects/${key.getString("project_id")}/messages:send")
            val connection = url.openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            connection.outputStream.use { it.write(body.toByteArray()) }
            val code = connection.responseCode
            if (code != 200) Log.w(TAG, "FCM send failed: $code ${connection.errorStream?.bufferedReader()?.readText()}")
            connection.disconnect()
        } catch (e: Exception) {
            Log.w(TAG, "FCM send failed", e)
        }
    }

    private fun serviceAccount(context: Context): JSONObject? = try {
        JSONObject(context.assets.open(KEY_FILE).bufferedReader().use { it.readText() })
    } catch (e: Exception) {
        Log.w(TAG, "Missing assets/$KEY_FILE: push notifications are off")
        null
    }

    // OAuth: a JWT signed with the service account's private key is swapped for an access token (valid 1 hour)
    @Synchronized
    private fun accessToken(key: JSONObject): String? {
        val now = System.currentTimeMillis()
        accessToken?.let { if (now < accessTokenExpires) return it }

        val seconds = now / 1000
        val header = base64Url(JSONObject().put("alg", "RS256").put("typ", "JWT").toString().toByteArray())
        val claims = base64Url(
            JSONObject()
                .put("iss", key.getString("client_email"))
                .put("scope", SCOPE)
                .put("aud", TOKEN_URL)
                .put("iat", seconds)
                .put("exp", seconds + 3600)
                .toString().toByteArray()
        )
        val unsigned = "$header.$claims"

        val pem = key.getString("private_key")
            .replace("-----BEGIN PRIVATE KEY-----", "")
            .replace("-----END PRIVATE KEY-----", "")
            .replace("\\s".toRegex(), "")
        val privateKey = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(Base64.decode(pem, Base64.DEFAULT)))
        val signer = Signature.getInstance("SHA256withRSA")
        signer.initSign(privateKey)
        signer.update(unsigned.toByteArray())
        val jwt = "$unsigned.${base64Url(signer.sign())}"

        val connection = URL(TOKEN_URL).openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        val form = "grant_type=" + URLEncoder.encode("urn:ietf:params:oauth:grant-type:jwt-bearer", "UTF-8") +
            "&assertion=" + URLEncoder.encode(jwt, "UTF-8")
        connection.outputStream.use { it.write(form.toByteArray()) }
        if (connection.responseCode != 200) {
            Log.w(TAG, "Token request failed: ${connection.errorStream?.bufferedReader()?.readText()}")
            connection.disconnect()
            return null
        }
        val response = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        connection.disconnect()
        accessToken = response.getString("access_token")
        // Renew a minute before it runs out
        accessTokenExpires = now + (response.optLong("expires_in", 3600) - 60) * 1000
        return accessToken
    }

    private fun base64Url(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
}
