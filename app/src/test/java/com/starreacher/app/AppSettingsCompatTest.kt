package com.starreacher.app

import com.starreacher.app.data.AppJson
import com.starreacher.app.data.AppSettings
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings written by older versions must still decode: new fields fall back to defaults. */
class AppSettingsCompatTest {

    @Test
    fun oldSettingsWithoutTheCheckupFieldsDecodeWithDefaults() {
        val old = """{
          "protocol": "FTP",
          "host": "nas.local",
          "port": 21,
          "share": "backups",
          "remotePath": "/starreacher",
          "username": "raph",
          "password": "secret",
          "autoSync": true,
          "syncIntervalMinutes": 60,
          "aiBaseUrl": "https://api.venice.ai/api/v1",
          "aiModel": "venice-uncensored",
          "aiApiKey": "key",
          "coachAdviceEnabled": true
        }"""
        val s = AppJson.decodeFromString<AppSettings>(old)
        assertEquals("FTP", s.protocol)
        assertEquals("nas.local", s.host)
        assertEquals("secret", s.password)
        assertEquals("key", s.aiApiKey)
        // Fields added after v0.5.2 fall back to their defaults.
        assertEquals("", s.checkupNudgeDayKey)
        assertEquals(0L, s.checkupSnoozeUntil)
        assertTrue(s.isRemoteConfigured())
        assertTrue(s.isAiConfigured())
    }

    @Test
    fun currentSettingsRoundTripKeepsTheCheckupFields() {
        val s = AppSettings(host = "h", checkupNudgeDayKey = "2026-12-28", checkupSnoozeUntil = 1234L)
        val back = AppJson.decodeFromString<AppSettings>(AppJson.encodeToString(s))
        assertEquals("2026-12-28", back.checkupNudgeDayKey)
        assertEquals(1234L, back.checkupSnoozeUntil)
    }
}
