package com.shik.app.content

import org.json.JSONArray
import org.json.JSONObject

/** Export helpers for user-selected contacts. No contacts are exported without an explicit selection. */
object ContactExportSerializer {

    fun toVCard(contacts: List<ShikContactRecord>): String = buildString {
        fun line(value: String) { append(value).append("\r\n") }
        contacts.forEach { contact ->
            line("BEGIN:VCARD")
            line("VERSION:3.0")
            line("FN:${escapeVCard(contact.displayName)}")
            line("N:${escapeVCard(contact.displayName)};;;;")
            contact.phoneNumbers.forEach { line("TEL;TYPE=CELL:${escapeVCard(it)}") }
            contact.emailAddresses.forEach { line("EMAIL;TYPE=INTERNET:${escapeVCard(it)}") }
            line("END:VCARD")
        }
    }

    fun toJson(contacts: List<ShikContactRecord>): String {
        val array = JSONArray()
        contacts.forEach { contact ->
            array.put(
                JSONObject()
                    .put("displayName", contact.displayName)
                    .put("phoneNumbers", JSONArray(contact.phoneNumbers))
                    .put("emailAddresses", JSONArray(contact.emailAddresses))
            )
        }
        return JSONObject()
            .put("format", "shik-contacts-v1")
            .put("contacts", array)
            .toString(2)
    }

    private fun escapeVCard(value: String): String = value
        .replace("\\", "\\\\")
        .replace(";", "\\;")
        .replace(",", "\\,")
        .replace("\r\n", "\\n")
        .replace("\n", "\\n")
        .replace("\r", "\\n")
}
