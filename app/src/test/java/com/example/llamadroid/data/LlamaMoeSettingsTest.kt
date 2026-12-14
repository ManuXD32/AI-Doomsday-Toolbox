package com.example.llamadroid.data

import android.content.SharedPreferences
import com.example.llamadroid.service.LlamaMoeOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LlamaMoeSettingsTest {
    private class MemPrefs : SharedPreferences {
        val map = HashMap<String, Any?>()
        override fun getAll() = map.toMap()
        override fun getString(k: String, d: String?) = map[k] as? String ?: d
        override fun getStringSet(k: String, d: MutableSet<String>?) = d
        override fun getInt(k: String, d: Int) = map[k] as? Int ?: d
        override fun getLong(k: String, d: Long) = map[k] as? Long ?: d
        override fun getFloat(k: String, d: Float) = map[k] as? Float ?: d
        override fun getBoolean(k: String, d: Boolean) = map[k] as? Boolean ?: d
        override fun contains(k: String) = map.containsKey(k)
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            val pending = HashMap<String, Any?>(); val removed = HashSet<String>()
            override fun putString(k: String, v: String?) = apply { pending[k] = v }
            override fun putStringSet(k: String, v: MutableSet<String>?) = apply { pending[k] = v }
            override fun putInt(k: String, v: Int) = apply { pending[k] = v }
            override fun putLong(k: String, v: Long) = apply { pending[k] = v }
            override fun putFloat(k: String, v: Float) = apply { pending[k] = v }
            override fun putBoolean(k: String, v: Boolean) = apply { pending[k] = v }
            override fun remove(k: String) = apply { removed += k }
            override fun clear() = apply { map.clear() }
            override fun commit(): Boolean { removed.forEach(map::remove); map.putAll(pending); return true }
            override fun apply() { commit() }
        }
    }

    @Test fun `engram table is bound to its model only`() {
        val prefs = MemPrefs()
        val settings = LlamaMoeSettings(prefs)
        settings.setEngramTable("/m/qwen4.gguf", "/t/qwen4_table.gguf_file")
        assertEquals("/t/qwen4_table.gguf_file", settings.optionsFor("/m/qwen4.gguf").engramTablePath)
        assertNull(settings.optionsFor("/m/gemma4.gguf").engramTablePath)
        assertNull(settings.optionsFor(null).engramTablePath)
        // Global edits never leak the table and a reload keeps the per-model map.
        settings.update { it.copy(engramTablePath = "/other", lazyMode = LlamaMoeOptions.LAZY_ON) }
        assertNull(settings.options.value.engramTablePath)
        assertEquals("/t/qwen4_table.gguf_file", LlamaMoeSettings(prefs).engramTableFor("/m/qwen4.gguf"))
        settings.setEngramTable("/m/qwen4.gguf", null)
        assertNull(settings.engramTableFor("/m/qwen4.gguf"))
    }
}
