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

    @Test
    fun oldSettingsWithoutDietFieldsDecodeWithDefaults() {
        val old = """{"protocol":"FTP","host":"nas.local"}"""
        val s = AppJson.decodeFromString<AppSettings>(old)
        assertEquals(0, s.carbsTargetGrams)
        assertEquals(0, s.fatTargetGrams)
        assertTrue(!s.dietReminderEnabled)
        assertEquals(19, s.dietReminderHour)
        assertEquals("", s.dietLastNotifiedDay)
    }

    @Test
    fun oldSettingsWithTheRemovedDeletionKeyStillDecode() {
        val old = """{"protocol":"FTP","host":"nas.local","confirmRemoteDeletions":true}"""
        val s = AppJson.decodeFromString<AppSettings>(old)
        assertEquals("nas.local", s.host)
        // New field defaults to 80% and survives a round trip.
        assertEquals(80, s.sfxVolume)
    }

    @Test
    fun currentSettingsRoundTripKeepsTheSfxVolume() {
        val s = AppSettings(sfxVolume = 35)
        val back = AppJson.decodeFromString<AppSettings>(AppJson.encodeToString(s))
        assertEquals(35, back.sfxVolume)
    }

    @Test
    fun currentSettingsRoundTripKeepsTheDietFields() {
        val s = AppSettings(
            carbsTargetGrams = 250,
            fatTargetGrams = 70,
            dietReminderEnabled = true,
            dietReminderHour = 20,
            dietLastNotifiedDay = "2026-12-29",
        )
        val back = AppJson.decodeFromString<AppSettings>(AppJson.encodeToString(s))
        assertEquals(250, back.carbsTargetGrams)
        assertEquals(70, back.fatTargetGrams)
        assertTrue(back.dietReminderEnabled)
        assertEquals(20, back.dietReminderHour)
        assertEquals("2026-12-29", back.dietLastNotifiedDay)
    }
}
