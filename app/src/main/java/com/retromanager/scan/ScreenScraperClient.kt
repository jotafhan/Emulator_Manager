package com.retromanager.scan

import com.retromanager.R
import com.retromanager.data.Rom
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

enum class SsRegion(val code: String, val labelRes: Int) {
    AUTO("auto", R.string.region_auto), BR("br", R.string.region_br), US("us", R.string.region_us),
    EU("eu", R.string.region_eu), JP("jp", R.string.region_jp), WOR("wor", R.string.region_wor)
}

enum class CoverStyle(val code: String, val labelRes: Int) {
    BOX_2D("box-2D", R.string.cover_2d), BOX_3D("box-3D", R.string.cover_3d), MIX("mixrbv2", R.string.cover_mix)
}

/** code: OK | AUTH | NET | OTHER */
data class SsTest(val code: String, val a: String = "", val b: String = "")

/**
 * Minimal ScreenScraper (api2) client. ROMs are identified by hash (MD5 / CRC) + size, so odd file names still match.
 * Needs a user account and the developer credentials ScreenScraper issues to the app developer.
 */
class ScreenScraperClient(
    private val c: SsCreds,
    private val region: SsRegion = SsRegion.AUTO,
    private val cover: CoverStyle = CoverStyle.BOX_2D
) {
    enum class Status { OK, NOT_FOUND, AUTH, QUOTA, ERROR }
    class Media(val url: String, val ext: String)
    class Lookup(
        val status: Status, val title: String? = null,
        val box: Media? = null, val shot: Media? = null, val video: Media? = null
    )

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun url(endpoint: String, extra: Map<String, String>): String {
        val p = linkedMapOf(
            "devid" to c.devId, "devpassword" to c.devPass, "softname" to "RetroROMMaster",
            "output" to "json", "ssid" to c.user, "sspassword" to c.pass
        )
        p.putAll(extra)
        return "https://api.screenscraper.fr/api2/$endpoint?" +
            p.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }
    }

    private fun get(url: String): Pair<Int, String>? = try {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 25_000
            conn.setRequestProperty("User-Agent", "RetroROMMaster/0.5")
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            code to (stream?.bufferedReader()?.use { it.readText() } ?: "")
        } finally {
            conn.disconnect()
        }
    } catch (e: Exception) {
        null
    }

    fun testLogin(): SsTest {
        val r = get(url("ssuserInfos.php", emptyMap())) ?: return SsTest("NET")
        return when (r.first) {
            200 -> try {
                val u = JSONObject(r.second).getJSONObject("response").getJSONObject("ssuser")
                SsTest("OK", c.user, "${u.optString("requeststoday", "?")}/${u.optString("maxrequestsperday", "?")}")
            } catch (e: Exception) { SsTest("OTHER") }
            401, 403 -> SsTest("AUTH")
            else -> SsTest("OTHER")
        }
    }

    fun lookup(rom: Rom, systemId: Int): Lookup {
        val params = linkedMapOf(
            "systemeid" to systemId.toString(), "romtype" to "rom",
            "romnom" to rom.name, "romtaille" to rom.size.toString()
        )
        rom.md5?.let { params["md5"] = it }
        rom.crc32?.let { params["crc"] = it.uppercase() }
        val u = url("jeuInfos.php", params)

        var attempt = 0
        while (true) {
            val r = get(u) ?: return Lookup(Status.ERROR)
            when (r.first) {
                200 -> return parse(r.second)
                404 -> return Lookup(Status.NOT_FOUND)
                401, 403 -> return Lookup(Status.AUTH)
                430, 431 -> return Lookup(Status.QUOTA)
                429 -> {
                    if (attempt++ >= 2) return Lookup(Status.ERROR)
                    Thread.sleep(3000)
                }
                else -> return Lookup(Status.ERROR)
            }
        }
    }

    private fun parse(body: String): Lookup {
        return try {
            val jeu = JSONObject(body).optJSONObject("response")?.optJSONObject("jeu")
                ?: return Lookup(Status.NOT_FOUND)
            val medias = jeu.optJSONArray("medias")
            Lookup(
                Status.OK,
                title = pickName(jeu.optJSONArray("noms")),
                box = pick(medias, listOf(cover.code, "box-2D"), "png"),
                shot = pick(medias, listOf("ss"), "png"),
                video = pick(medias, listOf("video-normalized", "video"), "mp4")
            )
        } catch (e: Exception) {
            Lookup(Status.ERROR)
        }
    }

    private val regionOrder: List<String> =
        (if (region == SsRegion.AUTO) emptyList() else listOf(region.code)) + listOf("wor", "us", "eu", "br", "ss", "jp")

    private fun pick(medias: JSONArray?, types: List<String>, defaultExt: String): Media? {
        if (medias == null) return null
        for (type in types) {
            var best: JSONObject? = null
            var bestRank = Int.MAX_VALUE
            for (i in 0 until medias.length()) {
                val m = medias.optJSONObject(i) ?: continue
                if (m.optString("type") != type || m.optString("url").isEmpty()) continue
                val rank = regionOrder.indexOf(m.optString("region")).let { if (it < 0) 99 else it }
                if (rank < bestRank) { best = m; bestRank = rank }
            }
            if (best != null) {
                val ext = best.optString("format").lowercase().ifEmpty { defaultExt }
                return Media(best.getString("url"), ext)
            }
        }
        return null
    }

    private fun pickName(noms: JSONArray?): String? {
        if (noms == null) return null
        for (region in listOf("us", "eu", "wor", "ss")) {
            for (i in 0 until noms.length()) {
                val n = noms.optJSONObject(i) ?: continue
                if (n.optString("region") == region && n.optString("text").isNotEmpty()) return n.getString("text")
            }
        }
        return noms.optJSONObject(0)?.optString("text")?.ifEmpty { null }
    }
}
