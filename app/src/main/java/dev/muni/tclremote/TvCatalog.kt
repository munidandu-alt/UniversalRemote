package dev.muni.tclremote

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class TvModelOption(
    val brand: String,
    val modelName: String,
    val protocol: TvProtocol,
    val irProfileId: String = "",
    val note: String = "",
)

/**
 * Curated catalog of popular TV brands and models so users can explicitly select their TV
 * if auto-discovery doesn't catch it (or if they prefer IR or manual IP setup).
 */
object TvCatalog {
    val brands: List<String> = listOf(
        "TCL",
        "Samsung",
        "LG",
        "Sony",
        "Roku",
        "Hisense",
        "Philips",
        "Vizio",
        "Panasonic",
        "Xiaomi / Mi TV",
        "Google / Chromecast",
        "Nvidia Shield",
        "Toshiba / Insignia",
        "Sharp / Onn / Other",
    )

    fun modelsForBrand(brand: String): List<TvModelOption> = when (brand) {
        "TCL" -> listOf(
            TvModelOption("TCL", "TCL Google TV / Android TV (2019+)", TvProtocol.ANDROID_TV, note = "Wi-Fi · Pairing code"),
            TvModelOption("TCL", "TCL Roku TV", TvProtocol.ROKU, note = "Wi-Fi · Instant ECP"),
            TvModelOption("TCL", "TCL Classic TV (IR Blaster)", TvProtocol.IR_BLASTER, "tcl_ir", "Phone IR emitter"),
        )
        "Samsung" -> listOf(
            TvModelOption("Samsung", "Samsung Smart TV Tizen (2016+)", TvProtocol.SAMSUNG_TIZEN, note = "Wi-Fi · Tap Allow on TV"),
            TvModelOption("Samsung", "Samsung TV (IR Blaster)", TvProtocol.IR_BLASTER, "samsung_ir", "Phone IR emitter"),
        )
        "LG" -> listOf(
            TvModelOption("LG", "LG webOS Smart TV", TvProtocol.LG_WEBOS, note = "Wi-Fi · Accept on TV"),
            TvModelOption("LG", "LG TV (IR Blaster)", TvProtocol.IR_BLASTER, "lg_ir", "Phone IR emitter"),
        )
        "Sony" -> listOf(
            TvModelOption("Sony", "Sony Bravia Google / Android TV", TvProtocol.ANDROID_TV, note = "Wi-Fi · Pairing code"),
            TvModelOption("Sony", "Sony Bravia / Classic (IR Blaster)", TvProtocol.IR_BLASTER, "sony_ir", "Phone IR emitter"),
        )
        "Roku" -> listOf(
            TvModelOption("Roku", "Roku Express / Stick / Ultra / Roku TV", TvProtocol.ROKU, note = "Wi-Fi · Instant ECP"),
            TvModelOption("Roku", "Roku TV (IR Blaster)", TvProtocol.IR_BLASTER, "tcl_ir", "Phone IR emitter"),
        )
        "Hisense" -> listOf(
            TvModelOption("Hisense", "Hisense Google TV / Android TV", TvProtocol.ANDROID_TV, note = "Wi-Fi · Pairing code"),
            TvModelOption("Hisense", "Hisense Roku TV", TvProtocol.ROKU, note = "Wi-Fi · Instant ECP"),
            TvModelOption("Hisense", "Hisense VIDAA / Classic (IR Blaster)", TvProtocol.IR_BLASTER, "hisense_ir", "Phone IR emitter"),
        )
        "Philips" -> listOf(
            TvModelOption("Philips", "Philips Android TV / Google TV", TvProtocol.ANDROID_TV, note = "Wi-Fi · Pairing code"),
            TvModelOption("Philips", "Philips Roku TV", TvProtocol.ROKU, note = "Wi-Fi · Instant ECP"),
            TvModelOption("Philips", "Philips TV (IR Blaster)", TvProtocol.IR_BLASTER, "philips_ir", "Phone IR emitter"),
        )
        "Vizio" -> listOf(
            TvModelOption("Vizio", "Vizio TV (IR Blaster)", TvProtocol.IR_BLASTER, "vizio_ir", "Phone IR emitter"),
        )
        "Panasonic" -> listOf(
            TvModelOption("Panasonic", "Panasonic Google TV / Android TV", TvProtocol.ANDROID_TV, note = "Wi-Fi · Pairing code"),
            TvModelOption("Panasonic", "Panasonic TV (IR Blaster)", TvProtocol.IR_BLASTER, "lg_ir", "Phone IR emitter"),
        )
        "Xiaomi / Mi TV" -> listOf(
            TvModelOption("Xiaomi", "Xiaomi / Mi TV / TV Box (Android TV)", TvProtocol.ANDROID_TV, note = "Wi-Fi · Pairing code"),
        )
        "Google / Chromecast" -> listOf(
            TvModelOption("Google", "Chromecast with Google TV / Streamer", TvProtocol.ANDROID_TV, note = "Wi-Fi · Pairing code"),
        )
        "Nvidia Shield" -> listOf(
            TvModelOption("Nvidia", "Nvidia Shield TV / Pro", TvProtocol.ANDROID_TV, note = "Wi-Fi · Pairing code"),
        )
        "Toshiba / Insignia" -> listOf(
            TvModelOption("Toshiba", "Toshiba / Insignia Google TV", TvProtocol.ANDROID_TV, note = "Wi-Fi · Pairing code"),
            TvModelOption("Toshiba", "Toshiba / Insignia TV (IR Blaster)", TvProtocol.IR_BLASTER, "toshiba_ir", "Phone IR emitter"),
        )
        else -> listOf(
            TvModelOption("Other", "Any Google TV / Android TV", TvProtocol.ANDROID_TV, note = "Wi-Fi · Pairing code"),
            TvModelOption("Other", "Any Roku TV / Streaming Stick", TvProtocol.ROKU, note = "Wi-Fi · Instant ECP"),
            TvModelOption("Other", "Universal NEC TV (IR Blaster)", TvProtocol.IR_BLASTER, "lg_ir", "Phone IR emitter"),
        )
    }
}

/**
 * Persists multiple saved TV profiles so users can switch rooms/TVs in one tap.
 */
class TvProfileStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("tv_profiles", Context.MODE_PRIVATE)

    fun loadAll(): MutableList<TvProfile> {
        val raw = prefs.getString(KEY_LIST, null) ?: return mutableListOf()
        val out = mutableListOf<TvProfile>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val proto = try {
                    TvProtocol.valueOf(o.optString("protocol", TvProtocol.ANDROID_TV.name))
                } catch (_: Exception) {
                    TvProtocol.ANDROID_TV
                }
                out += TvProfile(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    host = o.optString("host"),
                    protocol = proto,
                    brand = o.optString("brand"),
                    model = o.optString("model"),
                    irProfileId = o.optString("irProfileId"),
                )
            }
        } catch (_: Exception) {
        }
        return out
    }

    fun upsert(profile: TvProfile) {
        val all = loadAll()
        val idx = all.indexOfFirst {
            it.id == profile.id || (it.host.isNotBlank() && it.host == profile.host && it.protocol == profile.protocol)
        }
        if (idx >= 0) all[idx] = profile else all.add(0, profile)
        saveAll(all)
        setActiveId(profile.id)
    }

    fun remove(id: String) {
        val all = loadAll()
        all.removeAll { it.id == id }
        saveAll(all)
        if (activeId() == id) setActiveId(all.firstOrNull()?.id)
    }

    fun activeProfile(): TvProfile? {
        val all = loadAll()
        val id = activeId() ?: return all.firstOrNull()
        return all.firstOrNull { it.id == id } ?: all.firstOrNull()
    }

    fun activeId(): String? = prefs.getString(KEY_ACTIVE, null)

    fun setActiveId(id: String?) {
        val e = prefs.edit()
        if (id == null) e.remove(KEY_ACTIVE) else e.putString(KEY_ACTIVE, id)
        e.apply()
    }

    private fun saveAll(list: List<TvProfile>) {
        val arr = JSONArray()
        for (p in list) {
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("host", p.host)
                    .put("protocol", p.protocol.name)
                    .put("brand", p.brand)
                    .put("model", p.model)
                    .put("irProfileId", p.irProfileId)
            )
        }
        prefs.edit().putString(KEY_LIST, arr.toString()).apply()
    }

    companion object {
        private const val KEY_LIST = "profiles_json"
        private const val KEY_ACTIVE = "active_profile_id"
    }
}
