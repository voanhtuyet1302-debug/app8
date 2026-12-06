package com.bongdatv.box.data

import android.content.Context

class PrefsManager(context: Context) {
    private val prefs = context.getSharedPreferences("bongda_tv_prefs", Context.MODE_PRIVATE)

    fun getBaseUrl(): String {
        return prefs.getString(KEY_BASE_URL, DEFAULT_BASE_URL) ?: DEFAULT_BASE_URL
    }

    fun setBaseUrl(rawUrl: String) {
        var cleaned = rawUrl.trim().removeSuffix("/")
        if (cleaned.isNotEmpty() && !cleaned.startsWith("http://") && !cleaned.startsWith("https://")) {
            cleaned = "https://$cleaned"
        }
        if (cleaned.isNotEmpty()) {
            prefs.edit().putString(KEY_BASE_URL, cleaned).apply()
        }
    }

    companion object {
        private const val KEY_BASE_URL = "base_url"
        const val DEFAULT_BASE_URL = "https://xoilacz.ca"
    }
}
