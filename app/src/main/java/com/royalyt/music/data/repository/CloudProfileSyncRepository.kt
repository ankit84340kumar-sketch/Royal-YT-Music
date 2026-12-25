package com.royalyt.music.data.repository

import android.content.Context
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.firestore
import com.royalyt.music.R
import com.royalyt.music.data.local.UserAppPrefs
import kotlinx.coroutines.tasks.await

/**
 * Owner-isolated Firestore profile sync matching `/users/{userId}` schema in `firestore.rules`.
 * Requires authenticated Firebase user (Google Sign-In via Credential Manager; zero anonymous auth).
 */
class CloudProfileSyncRepository(private val context: Context) {

    private fun getFirestore(): FirebaseFirestore? {
        return runCatching {
            val dbId = context.getString(R.string.firestore_database_id).trim()
            if (dbId.isNotBlank() && dbId != "(default)") {
                Firebase.firestore(dbId)
            } else {
                Firebase.firestore
            }
        }.getOrNull()
    }

    suspend fun syncSignedInUserProfile(prefs: UserAppPrefs) {
        val currentUser = Firebase.auth.currentUser ?: return
        val email = currentUser.email?.trim().orEmpty()
        if (email.isBlank() || !currentUser.isEmailVerified) return
        val db = getFirestore() ?: return

        val docRef = db.collection("users").document(currentUser.uid)
        val displayName = currentUser.displayName?.trim().orEmpty().ifBlank { email.substringBefore("@") }.take(100)
        val handle = ("@" + email.substringBefore("@").replace(Regex("[^a-zA-Z0-9._]"), "")).take(60)
        val photoUrl = currentUser.photoUrl?.toString()?.take(600)
        val preferredCategories = prefs.playWeightCategoryScores.entries
            .sortedByDescending { it.value }
            .map { it.key }
            .take(25)
        val subscribedChannelNames = prefs.subscribedChannels.take(25)

        runCatching {
            val existingSnap = docRef.get().await()
            if (!existingSnap.exists()) {
                val createPayload = hashMapOf<String, Any>(
                    "userId" to currentUser.uid,
                    "email" to email,
                    "displayName" to displayName,
                    "channelHandle" to handle,
                    "authMethod" to "GOOGLE_CREDENTIAL",
                    "biometricLockEnabled" to prefs.biometricLockEnabled,
                    "preferredCategories" to preferredCategories,
                    "subscribedChannelNames" to subscribedChannelNames,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (!photoUrl.isNullOrBlank()) {
                    createPayload["photoUrl"] = photoUrl
                }
                docRef.set(createPayload).await()
            } else {
                val updates = hashMapOf<String, Any>(
                    "displayName" to displayName,
                    "channelHandle" to handle,
                    "authMethod" to "GOOGLE_CREDENTIAL",
                    "biometricLockEnabled" to prefs.biometricLockEnabled,
                    "preferredCategories" to preferredCategories,
                    "subscribedChannelNames" to subscribedChannelNames,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (!photoUrl.isNullOrBlank()) {
                    updates["photoUrl"] = photoUrl
                }
                docRef.update(updates).await()
            }
        }
    }
}
