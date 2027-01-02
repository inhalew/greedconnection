package com.greedconnection

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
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
    private val settingslock = Any()
    @Volatile private var cachedsettings: usersettings? = null
    @Volatile private var hasexplicitlang = false
    @Volatile private var cachedkey: SecretKey? = null

    fun loadsettings(): usersettings {
        val snap = cachedsettings
        if (snap != null) {
            return if (hasexplicitlang) snap else snap.copy(lang = detectlang())
        }
        synchronized(settingslock) {
            cachedsettings?.let {
                return if (hasexplicitlang) it else it.copy(lang = detectlang())
            }
            val rawlang = prefs.getString("lang", null)
            val matchedlang = applang.entries.firstOrNull { it.name == rawlang }
            hasexplicitlang = matchedlang != null
            val lang = matchedlang ?: detectlang()
            val rawtheme = prefs.getString("theme", null)
            val theme = themepref.entries.firstOrNull { it.key == rawtheme } ?: themepref.system
            val rawaspect = prefs.getString("aspect", null)
            val aspect = aspectmode.entries.firstOrNull { it.key == rawaspect } ?: aspectmode.fit
            val rawres = prefs.getString("resolution", null)
            val resolution = resmode.entries.firstOrNull { it.key == rawres } ?: resmode.native
            val raworient = prefs.getString("orientation", null)
            val orientation = orientmode.entries.firstOrNull { it.key == raworient } ?: orientmode.auto
            val scale = prefs.getInt("scalepercent", 100).coerceIn(75, 115)
            val loaded = usersettings(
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
            cachedsettings = loaded
            return loaded
        }
    }

    private inline fun updatesettings(edit: android.content.SharedPreferences.Editor.() -> Unit, transform: (usersettings) -> usersettings) {
        synchronized(settingslock) {
            prefs.edit().apply(edit).apply()
            cachedsettings = cachedsettings?.let(transform)
        }
    }

    fun savelang(lang: applang) {
        synchronized(settingslock) {
            hasexplicitlang = true
            prefs.edit().putString("lang", lang.name).apply()
            cachedsettings = cachedsettings?.copy(lang = lang)
        }
    }

    fun savetheme(theme: themepref) = updatesettings({ putString("theme", theme.key) }) { it.copy(theme = theme) }

    fun savenotifs(enabled: Boolean) = updatesettings({ putBoolean("notifsenabled", enabled) }) { it.copy(notifsenabled = enabled) }

    fun savewifionly(enabled: Boolean) = updatesettings({ putBoolean("wifionly", enabled) }) { it.copy(wifionly = enabled) }

    fun savecloudsaves(enabled: Boolean) = updatesettings({ putBoolean("cloudsaves", enabled) }) { it.copy(cloudsaves = enabled) }

    fun saveaspect(mode: aspectmode) = updatesettings({ putString("aspect", mode.key) }) { it.copy(aspect = mode) }

    fun saveresolution(mode: resmode) = updatesettings({ putString("resolution", mode.key) }) { it.copy(resolution = mode) }

    fun saveorientation(mode: orientmode) = updatesettings({ putString("orientation", mode.key) }) { it.copy(orientation = mode) }

    fun savescale(percent: Int) {
        val clamped = percent.coerceIn(75, 115)
        updatesettings({ putInt("scalepercent", clamped) }) { it.copy(scalepercent = clamped) }
    }

    fun savecutout(enabled: Boolean) = updatesettings({ putBoolean("usecutout", enabled) }) { it.copy(usecutout = enabled) }

    fun savekeepawake(enabled: Boolean) = updatesettings({ putBoolean("keepawake", enabled) }) { it.copy(keepawake = enabled) }

    fun savememorysaver(enabled: Boolean) = updatesettings({ putBoolean("memorysaver", enabled) }) { it.copy(memorysaver = enabled) }

    fun savetouchgestures(enabled: Boolean) = updatesettings({ putBoolean("touchgestures", enabled) }) { it.copy(touchgestures = enabled) }

    fun loadnotifasked(): Boolean = prefs.getBoolean("notifasked", false)

    fun savenotifasked(asked: Boolean) {
        prefs.edit().putBoolean("notifasked", asked).apply()
    }

    fun loadnotifdenials(): Int = prefs.getInt("notifdenials", 0)

    fun savenotifdenials(count: Int) {
        prefs.edit().putInt("notifdenials", count).apply()
    }

    fun loadinstalledmanifest(): Long = prefs.getLong("installedmanifest", 0L)

    fun saveinstalledmanifest(gid: Long) {
        prefs.edit().putLong("installedmanifest", gid).apply()
    }

    fun loadinstalleddepot(): Int = prefs.getInt("installeddepot", 0)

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

    fun haspendingcloud(): Boolean = prefs.getBoolean("pendingcloud", false)

    fun setpendingcloud(pending: Boolean) {
        prefs.edit().putBoolean("pendingcloud", pending).apply()
    }

    fun loadsessionpreview(): savedsession? {
        val account = prefs.getString("accountname", null).orEmpty()
        if (account.isEmpty() || secret.getString("refreshtoken", null).isNullOrEmpty()) return null
        val ownedint = prefs.getInt("owned", -1)
        val mins = prefs.getInt("playtimemins", -1)
        val files = prefs.getInt("cloudfiles", -1)
        return savedsession(
            accountname = account,
            personaname = prefs.getString("personaname", account).orEmpty().ifEmpty { account },
            steamid = prefs.getLong("steamid", 0L),
            refreshtoken = "",
            guarddata = "",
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

    fun loadsession(): savedsession? {
        val preview = loadsessionpreview() ?: return null
        val refresh = decrypt(secret.getString("refreshtoken", null), "refreshtoken")
        if (refresh.isEmpty()) return null
        return preview.copy(
            refreshtoken = refresh,
            guarddata = decrypt(secret.getString("guarddata", null), "guarddata")
        )
    }

    fun savetokens(account: String, refresh: String, guard: String): Boolean {
        val pair = encryptpair(refresh, "refreshtoken", guard, "guarddata") ?: return false
        val encrefresh = pair.first
        val encguard = pair.second
        val ed = secret.edit()
        ed.putString("refreshtoken", encrefresh)
        ed.remove("accesstoken")
        if (encguard != null) {
            ed.putString("guarddata", encguard)
        } else {
            ed.remove("guarddata")
        }
        val secok = ed.commit()
        if (!secok) return false
        val prevaccount = prefs.getString("accountname", null)
        return synchronized(achlock) {
            val ped = prefs.edit().putString("accountname", account)
            if (prevaccount != null && !prevaccount.equals(account, ignoreCase = true)) {
                ped.remove("personaname")
                    .remove("steamid")
                    .remove("owned")
                    .remove("playtimemins")
                    .remove("achdone")
                    .remove("achtotal")
                    .remove("cloudfiles")
                    .remove("pendingach")
                    .remove("pendingcloud")
            }
            ped.commit()
        }
    }

    fun loadguarddata(): String = decrypt(secret.getString("guarddata", null), "guarddata")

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

    fun clearsession(sync: Boolean = false) {
        synchronized(achlock) {
            val ped = prefs.edit()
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
            if (sync) ped.commit() else ped.apply()
        }
        val sed = secret.edit()
            .remove("refreshtoken")
            .remove("accesstoken")
            .remove("guarddata")
        if (sync) sed.commit() else sed.apply()
    }

    private fun resetkey() {
        synchronized(keylock) {
            cachedkey = null
            runCatching {
                val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                if (ks.containsAlias(keyalias)) ks.deleteEntry(keyalias)
            }
        }
    }

    private fun generatekey(): SecretKey {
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
        val created = gen.generateKey()
        cachedkey = created
        return created
    }

    private fun secretkey(): SecretKey {
        cachedkey?.let { return it }
        synchronized(keylock) {
            cachedkey?.let { return it }
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (ks.containsAlias(keyalias)) {
                val existing = runCatching { ks.getKey(keyalias, null) as? SecretKey }.getOrNull()
                if (existing != null) {
                    cachedkey = existing
                    return existing
                }
                runCatching { ks.deleteEntry(keyalias) }
            }
            return generatekey()
        }
    }

    private fun encryptonce(plain: String, aad: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretkey())
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        val bytes = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + bytes.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(bytes, 0, combined, 1 + iv.size, bytes.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun encryptpair(
        firstplain: String,
        firstaad: String,
        secondplain: String,
        secondaad: String
    ): Pair<String, String?>? {
        if (firstplain.isEmpty()) return null
        return try {
            val first = encryptonce(firstplain, firstaad)
            val second = if (secondplain.isNotEmpty()) encryptonce(secondplain, secondaad) else null
            first to second
        } catch (t: GeneralSecurityException) {
            Log.w("greedstorage", "encrypt retry after key reset: ${t.javaClass.simpleName}")
            resetkey()
            runCatching {
                val first = encryptonce(firstplain, firstaad)
                val second = if (secondplain.isNotEmpty()) encryptonce(secondplain, secondaad) else null
                first to second
            }.onFailure {
                Log.w("greedstorage", "encrypt failed: ${it.javaClass.simpleName}")
            }.getOrNull()
        } catch (t: Throwable) {
            Log.w("greedstorage", "encrypt failed: ${t.javaClass.simpleName}")
            null
        }
    }

    private fun decrypt(encoded: String?, aad: String): String {
        if (encoded.isNullOrEmpty()) return ""
        val combined = runCatching { Base64.decode(encoded, Base64.NO_WRAP) }.getOrNull() ?: return ""
        if (combined.size < 29) return ""
        val ivlen = combined[0].toInt() and 0xFF
        if (ivlen !in 12..16 || combined.size < 1 + ivlen + 16) return ""
        val iv = combined.copyOfRange(1, 1 + ivlen)
        val data = combined.copyOfRange(1 + ivlen, combined.size)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretkey(), GCMParameterSpec(128, iv))
            cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
            String(cipher.doFinal(data), Charsets.UTF_8)
        } catch (e: AEADBadTagException) {
            runCatching {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, secretkey(), GCMParameterSpec(128, iv))
                String(cipher.doFinal(data), Charsets.UTF_8)
            }.onFailure {
                Log.w("greedstorage", "decrypt legacy failed: ${it.javaClass.simpleName}")
            }.getOrDefault("")
        } catch (t: GeneralSecurityException) {
            Log.w("greedstorage", "decrypt key error: ${t.javaClass.simpleName}")
            resetkey()
            ""
        } catch (t: Throwable) {
            Log.w("greedstorage", "decrypt failed: ${t.javaClass.simpleName}")
            ""
        }
    }
}
