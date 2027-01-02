package com.greedconnection

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class themepref(val key: String) {
    system("system"),
    light("light"),
    dark("dark")
}

enum class aspectmode(val key: String) {
    fit("fit"),
    fill("fill"),
    stretch("stretch")
}

enum class resmode(val key: String, val factor: Float) {
    native("native", 1f),
    balanced("balanced", 0.75f),
    low("low", 0.5f)
}

enum class orientmode(val key: String) {
    auto("auto"),
    landscape("landscape"),
    portrait("portrait")
}

data class usersettings(
    val lang: applang,
    val theme: themepref,
    val notifsenabled: Boolean,
    val wifionly: Boolean,
    val cloudsaves: Boolean,
    val aspect: aspectmode,
    val resolution: resmode,
    val orientation: orientmode,
    val scalepercent: Int,
    val usecutout: Boolean,
    val keepawake: Boolean,
    val memorysaver: Boolean,
    val touchgestures: Boolean
)

data class savedsession(
    val accountname: String,
    val personaname: String,
    val steamid: Long,
    val refreshtoken: String,
    val guarddata: String,
    val owned: Boolean?,
    val playtimemins: Int?,
    val achdone: Int,
    val achtotal: Int,
    val cloudfiles: Int?
)

class appstorage(context: Context) {
    private val prefs = context.getSharedPreferences("greedprefs", Context.MODE_PRIVATE)
    private val secret = context.getSharedPreferences("greedsecret", Context.MODE_PRIVATE)
    private val keyalias = "greedsteamkey"
    private val keylock = Any()
    private val achlock = Any()

    fun loadsettings(): usersettings {
        val rawlang = prefs.getString("lang", null)
        val lang = applang.entries.firstOrNull { it.name == rawlang } ?: detectlang()
        val rawtheme = prefs.getString("theme", null)
        val theme = themepref.entries.firstOrNull { it.key == rawtheme } ?: themepref.system
        val rawaspect = prefs.getString("aspect", null)
        val aspect = aspectmode.entries.firstOrNull { it.key == rawaspect } ?: aspectmode.fit
        val rawres = prefs.getString("resolution", null)
        val resolution = resmode.entries.firstOrNull { it.key == rawres } ?: resmode.native
        val raworient = prefs.getString("orientation", null)
        val orientation = orientmode.entries.firstOrNull { it.key == raworient } ?: orientmode.auto
        val scale = prefs.getInt("scalepercent", 100).coerceIn(75, 115)
        return usersettings(
            lang = lang,
            theme = theme,
            notifsenabled = prefs.getBoolean("notifsenabled", true),
            wifionly = prefs.getBoolean("wifionly", false),
            cloudsaves = prefs.getBoolean("cloudsaves", true),
            aspect = aspect,
            resolution = resolution,
            orientation = orientation,
            scalepercent = scale,
            usecutout = prefs.getBoolean("usecutout", true),
            keepawake = prefs.getBoolean("keepawake", true),
            memorysaver = prefs.getBoolean("memorysaver", true),
            touchgestures = prefs.getBoolean("touchgestures", true)
        )
    }

    fun savelang(lang: applang) {
        prefs.edit().putString("lang", lang.name).apply()
    }

    fun savetheme(theme: themepref) {
        prefs.edit().putString("theme", theme.key).apply()
    }

    fun savenotifs(enabled: Boolean) {
        prefs.edit().putBoolean("notifsenabled", enabled).apply()
    }

    fun savewifionly(enabled: Boolean) {
        prefs.edit().putBoolean("wifionly", enabled).apply()
    }

    fun savecloudsaves(enabled: Boolean) {
        prefs.edit().putBoolean("cloudsaves", enabled).apply()
    }

    fun saveaspect(mode: aspectmode) {
        prefs.edit().putString("aspect", mode.key).apply()
    }

    fun saveresolution(mode: resmode) {
        prefs.edit().putString("resolution", mode.key).apply()
    }

    fun saveorientation(mode: orientmode) {
        prefs.edit().putString("orientation", mode.key).apply()
    }

    fun savescale(percent: Int) {
        prefs.edit().putInt("scalepercent", percent.coerceIn(75, 115)).apply()
    }

    fun savecutout(enabled: Boolean) {
        prefs.edit().putBoolean("usecutout", enabled).apply()
    }

    fun savekeepawake(enabled: Boolean) {
        prefs.edit().putBoolean("keepawake", enabled).apply()
    }

    fun savememorysaver(enabled: Boolean) {
        prefs.edit().putBoolean("memorysaver", enabled).apply()
    }

    fun savetouchgestures(enabled: Boolean) {
        prefs.edit().putBoolean("touchgestures", enabled).apply()
    }

    fun loadinstalledmanifest(): Long {
        return prefs.getLong("installedmanifest", 0L)
    }

    fun saveinstalledmanifest(gid: Long) {
        prefs.edit().putLong("installedmanifest", gid).apply()
    }

    fun loadinstalleddepot(): Int {
        return prefs.getInt("installeddepot", 0)
    }

    fun saveinstalleddepot(id: Int) {
        prefs.edit().putInt("installeddepot", id).apply()
    }

    fun loadloginid(): Int {
        synchronized(keylock) {
            val existing = prefs.getInt("loginid", 0)
            if (existing != 0) return existing
            var next = 0
            val rng = SecureRandom()
            while (next == 0) next = rng.nextInt()
            prefs.edit().putInt("loginid", next).apply()
            return next
        }
    }

    fun loadpendingachievements(): Set<String> {
        synchronized(achlock) {
            return prefs.getStringSet("pendingach", emptySet())?.toSet().orEmpty()
        }
    }

    fun addpendingachievement(name: String) {
        synchronized(achlock) {
            val next = prefs.getStringSet("pendingach", emptySet())?.toMutableSet() ?: mutableSetOf()
            next.add(name)
            prefs.edit().putStringSet("pendingach", next).apply()
        }
    }

    fun removependingachievement(name: String) {
        synchronized(achlock) {
            val next = prefs.getStringSet("pendingach", emptySet())?.toMutableSet() ?: return
            if (next.remove(name)) {
                prefs.edit().putStringSet("pendingach", next).apply()
            }
        }
    }

    fun haspendingcloud(): Boolean {
        return prefs.getBoolean("pendingcloud", false)
    }

    fun setpendingcloud(pending: Boolean) {
        prefs.edit().putBoolean("pendingcloud", pending).apply()
    }

    fun loadsession(): savedsession? {
        val account = prefs.getString("accountname", null).orEmpty()
        val refresh = decrypt(secret.getString("refreshtoken", null), "refreshtoken")
        if (account.isEmpty() || refresh.isEmpty()) return null
        val ownedint = prefs.getInt("owned", -1)
        val mins = prefs.getInt("playtimemins", -1)
        val files = prefs.getInt("cloudfiles", -1)
        return savedsession(
            accountname = account,
            personaname = prefs.getString("personaname", account).orEmpty().ifEmpty { account },
            steamid = prefs.getLong("steamid", 0L),
            refreshtoken = refresh,
            guarddata = decrypt(secret.getString("guarddata", null), "guarddata"),
            owned = when (ownedint) {
                1 -> true
                0 -> false
                else -> null
            },
            playtimemins = if (mins >= 0) mins else null,
            achdone = prefs.getInt("achdone", 0),
            achtotal = prefs.getInt("achtotal", 0),
            cloudfiles = if (files >= 0) files else null
        )
    }

    fun savetokens(account: String, refresh: String, guard: String): Boolean {
        val encrefresh = encrypt(refresh, "refreshtoken") ?: return false
        val encguard = if (guard.isNotEmpty()) encrypt(guard, "guarddata") else null
        val ed = secret.edit()
        ed.putString("refreshtoken", encrefresh)
        ed.remove("accesstoken")
        if (encguard != null) {
            ed.putString("guarddata", encguard)
        } else if (guard.isEmpty()) {
            ed.remove("guarddata")
        }
        val secok = ed.commit()
        val prefok = prefs.edit().putString("accountname", account).commit()
        return secok && prefok
    }

    fun loadguarddata(): String {
        return decrypt(secret.getString("guarddata", null), "guarddata")
    }

    fun saveprofile(
        steamid: Long,
        personaname: String,
        owned: Boolean?,
        playtimemins: Int?,
        achdone: Int,
        achtotal: Int,
        cloudfiles: Int?
    ) {
        prefs.edit()
            .putLong("steamid", steamid)
            .putString("personaname", personaname)
            .putInt("owned", when (owned) { true -> 1; false -> 0; null -> -1 })
            .putInt("playtimemins", playtimemins ?: -1)
            .putInt("achdone", achdone)
            .putInt("achtotal", achtotal)
            .putInt("cloudfiles", cloudfiles ?: -1)
            .apply()
    }

    fun clearsession() {
        prefs.edit()
            .remove("accountname")
            .remove("personaname")
            .remove("steamid")
            .remove("owned")
            .remove("playtimemins")
            .remove("achdone")
            .remove("achtotal")
            .remove("cloudfiles")
            .remove("pendingach")
            .remove("pendingcloud")
            .commit()
        secret.edit()
            .remove("refreshtoken")
            .remove("accesstoken")
            .remove("guarddata")
            .commit()
    }

    private fun secretkey(): SecretKey {
        synchronized(keylock) {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (ks.containsAlias(keyalias)) {
                val existing = ks.getKey(keyalias, null) as? SecretKey
                if (existing != null) return existing
            }
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            val spec = KeyGenParameterSpec.Builder(
                keyalias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            gen.init(spec)
            return gen.generateKey()
        }
    }

    private fun encrypt(plain: String, aad: String): String? {
        if (plain.isEmpty()) return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, secretkey())
            cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
            val iv = cipher.iv
            val bytes = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(1 + iv.size + bytes.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(bytes, 0, combined, 1 + iv.size, bytes.size)
            Base64.encodeToString(combined, Base64.NO_WRAP)
        }.onFailure {
            Log.w("greedstorage", "encrypt failed: ${it.javaClass.simpleName}")
        }.getOrNull()
    }

    private fun decrypt(encoded: String?, aad: String): String {
        if (encoded.isNullOrEmpty()) return ""
        val combined = runCatching { Base64.decode(encoded, Base64.NO_WRAP) }.getOrNull() ?: return ""
        if (combined.size < 29) return ""
        val ivlen = combined[0].toInt() and 0xFF
        if (ivlen !in 12..16 || combined.size < 1 + ivlen + 16) return ""
        val iv = combined.copyOfRange(1, 1 + ivlen)
        val data = combined.copyOfRange(1 + ivlen, combined.size)
        val withaad = runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretkey(), GCMParameterSpec(128, iv))
            cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
            String(cipher.doFinal(data), Charsets.UTF_8)
        }.getOrNull()
        if (withaad != null) return withaad
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretkey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(data), Charsets.UTF_8)
        }.onFailure {
            Log.w("greedstorage", "decrypt failed: ${it.javaClass.simpleName}")
        }.getOrDefault("")
    }
}
