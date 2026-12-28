package io.github.nathanbland.passandplay.updates

import org.json.JSONException
import org.json.JSONObject

/** A published version, and the APK that installs it. */
data class Release(val version: String, val url: String, val size: Long, val sha256: String) {
    fun toJson(): String =
        JSONObject().put("version", version).put("url", url).put("size", size).put("sha256", sha256).toString()

    companion object {
        /** Reads what [toJson] wrote, or null. */
        fun fromJson(text: String): Release? = try {
            JSONObject(text).run { Release(getString("version"), getString("url"), getLong("size"), getString("sha256")) }
        } catch (_: JSONException) {
            null
        }

        /** Reads GitHub's description of a release, or null if it has no APK with a checksum. */
        fun fromGitHub(text: String): Release? = try {
            val json = JSONObject(text)
            val assets = json.getJSONArray("assets")
            List(assets.length(), assets::getJSONObject).find { it.getString("name").endsWith(".apk") }?.let { apk ->
                val digest = apk.optString("digest")
                if (!digest.startsWith(SHA256)) return null
                Release(
                    json.getString("tag_name").removePrefix("v"),
                    apk.getString("browser_download_url"),
                    apk.getLong("size"),
                    digest.removePrefix(SHA256),
                )
            }
        } catch (_: JSONException) {
            null
        }

        private const val SHA256 = "sha256:"
    }
}
