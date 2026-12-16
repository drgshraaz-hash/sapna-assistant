package com.sapna.assistant.core

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat

data class ContactMatch(val name: String, val number: String)

/** Reads the user's contacts (with permission) to resolve names from voice commands. */
object ContactsHelper {

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED

    /** Fuzzy-find a contact whose display name best matches [query]. */
    fun findContact(context: Context, query: String): ContactMatch? {
        if (!hasPermission(context) || query.isBlank()) return null
        val q = query.trim().lowercase()
        val candidates = ArrayList<ContactMatch>()
        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(0) ?: continue
                    val number = c.getString(1) ?: continue
                    candidates.add(ContactMatch(name, number))
                }
            }
        } catch (t: Throwable) {
            return null
        }
        // exact / contains / word-prefix match, case-insensitive
        return candidates.firstOrNull { it.name.lowercase() == q }
            ?: candidates.firstOrNull { it.name.lowercase().contains(q) }
            ?: candidates.firstOrNull { contact ->
                q.split(" ").any { word -> word.length > 2 && contact.name.lowercase().contains(word) }
            }
    }

    fun search(context: Context, query: String, limit: Int = 30): List<ContactMatch> {
        if (!hasPermission(context)) return emptyList()
        val out = ArrayList<ContactMatch>()
        val q = query.trim().lowercase()
        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                if (q.isEmpty()) null else "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
                if (q.isEmpty()) null else arrayOf("%$q%"),
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC"
            )?.use { c ->
                while (c.moveToNext() && out.size < limit) {
                    val name = c.getString(0) ?: continue
                    val number = c.getString(1) ?: continue
                    if (out.none { it.name == name }) out.add(ContactMatch(name, number))
                }
            }
        } catch (_: Throwable) {
        }
        return out
    }
}
