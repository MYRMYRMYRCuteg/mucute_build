package com.radiantbyte.novaclient.game

import android.content.Context
import android.util.Log
import com.google.gson.JsonParser
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * 网易账号管理器
 * 存储用户输入的网易Cookie（含 sauth_json 双层 JSON），解析 uid / nickname。
 * 启用后，代理登录走网易离线链路（OfflineLoginPacketListener）。
 */
object NeteaseAccountManager {
    private const val TAG = "NeteaseAccount"
    private const val PREFS = "netease_account"
    private const val KEY_COOKIE = "cookie"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_UID = "uid"
    private const val KEY_NICKNAME = "nickname"
    private const val KEY_VALID = "valid"

    var cookie: String? = null
        private set
    var uid: String? = null
        private set
    var nickname: String? = null
        private set
    var enabled: Boolean by androidx.compose.runtime.mutableStateOf(false)
        private set
    var isValid: Boolean by androidx.compose.runtime.mutableStateOf(false)
        private set

    fun init(context: Context) {
        runCatching {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            cookie = prefs.getString(KEY_COOKIE, null)
            uid = prefs.getString(KEY_UID, null)
            nickname = prefs.getString(KEY_NICKNAME, null)
            enabled = prefs.getBoolean(KEY_ENABLED, false)
            isValid = prefs.getBoolean(KEY_VALID, false)
        }.onFailure { Log.e(TAG, "init failed", it) }
    }

    /**
     * 扫描 Cookie，返回 (uid, nickname) 或 null。
     * 支持：Cookie 头 (k=v; k2=v2) / 普通 JSON / sauth_json 双层 JSON。
     */
    fun scan(cookieText: String): Pair<String, String>? {
        if (cookieText.isBlank()) return null
        return runCatching {
            val map = if (cookieText.trimStart().startsWith("{")) {
                val obj = JsonParser.parseString(cookieText).asJsonObject
                val outer = obj.entrySet().associate { (k, v) -> k to v.takeIf { it.isJsonPrimitive }?.asString }
                val sauthRaw = outer["sauth_json"] ?: outer["sauth"] ?: outer["SAUTH_JSON"]
                if (sauthRaw != null) {
                    val inner = JsonParser.parseString(sauthRaw).asJsonObject
                    inner.entrySet().associate { (k, v) -> k to v.takeIf { it.isJsonPrimitive }?.asString } + outer
                } else outer
            } else {
                cookieText.split(";")
                    .mapNotNull {
                        val idx = it.indexOf('=')
                        if (idx > 0) it.substring(0, idx).trim() to it.substring(idx + 1).trim()
                        else null
                    }
                    .toMap()
            }
            val extractedUid = map["nid"] ?: map["uid"] ?: map["netease_uid"]
            ?: map["x-netease-uid"] ?: map["yynetid"] ?: map["sdkuid"]
            val extractedNick = map["nickname"] ?: map["nt"] ?: map["netease_nickname"]
            ?: map["nickName"] ?: map["username"]
            if (extractedUid.isNullOrBlank()) {
                Log.w(TAG, "scan: no uid found, keys=${map.keys}")
                null
            } else {
                extractedUid to (extractedNick ?: "NeteasePlayer")
            }
        }.getOrNull()
    }

    fun save(context: Context, cookieText: String, parsedUid: String, parsedNick: String) {
        cookie = cookieText
        uid = parsedUid
        nickname = parsedNick
        isValid = true
        enabled = true
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            putString(KEY_COOKIE, cookieText)
            putString(KEY_UID, parsedUid)
            putString(KEY_NICKNAME, parsedNick)
            putBoolean(KEY_ENABLED, true)
            putBoolean(KEY_VALID, true)
            apply()
        }
        Log.i(TAG, "saved netease cookie uid=$parsedUid nick=$parsedNick")
    }

    fun clear(context: Context) {
        cookie = null
        uid = null
        nickname = null
        isValid = false
        enabled = false
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    fun setEnabled(context: Context, value: Boolean) {
        enabled = value
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_ENABLED, value).apply()
    }

    fun shouldUseNetease(): Boolean = enabled && isValid && !cookie.isNullOrBlank()
}
