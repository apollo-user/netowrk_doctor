package com.wanmu.netdoctor

import android.content.Context

/** 轻量本地配置（SharedPreferences），不涉及任何云端。 */
object Prefs {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("netdoctor", Context.MODE_PRIVATE)

    fun str(ctx: Context, key: String, def: String = ""): String =
        sp(ctx).getString(key, def) ?: def

    fun put(ctx: Context, key: String, value: String) {
        sp(ctx).edit().putString(key, value).apply()
    }

    fun bool(ctx: Context, key: String, def: Boolean = false): Boolean =
        sp(ctx).getBoolean(key, def)

    fun putBool(ctx: Context, key: String, value: Boolean) {
        sp(ctx).edit().putBoolean(key, value).apply()
    }

    // 常用键
    const val KEY_IP_API = "ip_api"           // 归属地查询 API 模板，{ip} 占位
    const val KEY_AI_BASE = "ai_base"         // OpenAI 兼容 baseUrl
    const val KEY_AI_KEY = "ai_key"
    const val KEY_AI_MODEL = "ai_model"
    const val KEY_EXPORT_DIR = "export_dir"
}
