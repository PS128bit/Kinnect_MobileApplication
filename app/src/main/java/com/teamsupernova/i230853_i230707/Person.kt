package com.teamsupernova.i230853_i230707

import com.google.firebase.database.DataSnapshot
import org.json.JSONObject

/*
  One user as shown in lists: search results, friends, friend requests. photo / cover are server paths.
 */
data class Person(
    val uid: String,
    val name: String,
    val username: String,
    val photo: String?,
    var mutual: Int = 0,
    val cover: String? = null,
    val bio: String = "",
    val online: Boolean = false,
    val lastSeen: Long = 0L,
    val createdAt: Long = 0L
) {
    companion object {
        // A user from the web services (public_user in the backend)
        fun from(json: JSONObject): Person = Person(
            uid = json.getString("id"),
            name = json.optString("name"),
            username = json.stringOrNull("username") ?: "",
            photo = json.stringOrNull("photo"),
            mutual = json.optInt("mutual"),
            cover = json.stringOrNull("cover"),
            bio = json.stringOrNull("bio") ?: "",
            online = json.optBoolean("online"),
            lastSeen = json.optLong("last_seen"),
            createdAt = json.optLong("created_at")
        )

        // users/{uid} snapshot → Person (screens still on Firebase until their step)
        fun from(snapshot: DataSnapshot): Person? {
            val uid = snapshot.key ?: return null
            return Person(
                uid = uid,
                name = Session.displayName(snapshot),
                username = snapshot.child("username").getValue(String::class.java) ?: "",
                photo = snapshot.child("photo").getValue(String::class.java)
            )
        }
    }
}
