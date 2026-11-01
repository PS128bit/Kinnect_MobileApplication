package com.teamsupernova.i230853_i230707

import com.google.firebase.database.DataSnapshot

/*
  One user as shown in lists: search results, friends, friend requests.
 */
data class Person(
    val uid: String,
    val name: String,
    val username: String,
    val photo: String?,
    var mutual: Int = 0
) {
    companion object {
        // users/{uid} snapshot → Person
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