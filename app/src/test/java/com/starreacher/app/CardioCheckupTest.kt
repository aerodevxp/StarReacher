package com.starreacher.app

import com.starreacher.app.data.CardioCalc
import com.starreacher.app.data.Checkup
import com.starreacher.app.data.CheckupCadence
import com.starreacher.app.data.CoachProfile
import com.starreacher.app.data.HealthCalc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthCalcTest {
    @Test
    fun parsesWeightsInKgAndLbs() {
        assertEquals(82.0, HealthCalc.parseKg("82 kg")!!, 0.01)
        assertEquals(81.65, HealthCalc.parseKg("180 lbs")!!, 0.01)
        assertEquals(81.65, HealthCalc.parseKg("180")!!, 0.01)
        assertEquals(180.0, HealthCalc.parseWeightLbs("180 lbs")!!, 0.1)
        assertNull(HealthCalc.parseKg(""))
        assertNull(HealthCalc.parseKg("n/a"))
    }

    @Test
    fun parsesHeights() {
        assertEquals(180.0, HealthCalc.parseHeightCm("180 cm")!!, 0.1)
        assertEquals(180.34, HealthCalc.parseHeightCm("5'11")!!, 0.1)
        assertEquals(180.0, HealthCalc.parseHeightCm("1.8 m")!!, 0.1)
        assertEquals(180.34, HealthCalc.parseHeightCm("71 in")!!, 0.1)
        assertNull(HealthCalc.parseHeightCm(""))
    }

    @Test
    fun newestCheckupOverridesProfileForCalorieBaseline() {
        val profile = CoachProfile(bodyWeight = "175 lbs", height = "5'10")
        val checkup = Checkup(createdAt = 2_000L, weight = "180 lbs", height = "180 cm")
        val baseline = HealthCalc.resolve(profile, listOf(checkup))
        assertEquals(81.65, baseline.weightKg!!, 0.05)
        assertEquals(180.0, baseline.heightCm!!, 0.05)
        assertTrue(baseline.weightFrom.startsWith("check-up"))

        val fromProfile = HealthCalc.resolve(profile, emptyList())
        assertEquals(79.38, fromProfile.weightKg!!, 0.05)
        assertEquals("Settings", fromProfile.weightFrom)
    }

    @Test
    fun checkupMetricLookupsParseEachField() {
        val c = Checkup(weight = "180 lbs", bodyFat = "17%", restingHr = "58", waist = "85 cm")
        assertEquals(180.0, c.metric(HealthCalc.METRIC_WEIGHT)!!, 0.1)
        assertEquals(17.0, c.metric(HealthCalc.METRIC_BODY_FAT)!!, 0.01)
        assertEquals(58.0, c.metric(HealthCalc.METRIC_RESTING_HR)!!, 0.01)
        assertEquals(33.46, c.metric(HealthCalc.METRIC_WAIST)!!, 0.05)
    }
}

class CardioCalcTest {
    @Test
    fun estimatesCaloriesFromMetWeightAndTime() {
        // 5 km in 30 min = 10 km/h -> run MET 11.0 -> 11 * 80 kg * 0.5 h = 440 kcal
        val run = CardioCalc.estimateKcal(80.0, 1_800_000L, 5.0, "Run")!!
        assertEquals(440.0, run, 0.5)
        // 2.5 km in 30 min = 5 km/h -> walk MET 3.5 -> 140 kcal
        val walk = CardioCalc.estimateKcal(80.0, 1_800_000L, 2.5, "Walk")!!
        assertEquals(140.0, walk, 0.5)
        // Without a weight or a distance there is no honest estimate.
        assertNull(CardioCalc.estimateKcal(null, 1_800_000L, 5.0))
        assertNull(CardioCalc.estimateKcal(80.0, 1_800_000L, 0.0))
    }

    @Test
    fun formatsPaceAndDistance() {
        assertEquals("5:00 /km", CardioCalc.formatPace(1_500_000L, 5.0))
        assertEquals("no distance", CardioCalc.formatKm(0.0))
        assertEquals("5.00 km", CardioCalc.formatKm(5.0))
        assertEquals(5.0, CardioCalc.parseKm("5,0")!!, 0.001)
    }

    @Test
    fun heightScalesTheRestingRateTheMetIsAppliedTo() {
        // Mifflin-St Jeor midpoint (sex-neutral, age assumed 30): 10w + 6.25h - 150 - 78 kcal/day.
        assertEquals(70.7, CardioCalc.restingKcalPerHour(80.0, 180.0), 0.1)
        // Without a plausible height the conventional 1 kcal/kg/h is used.
        assertEquals(80.0, CardioCalc.restingKcalPerHour(80.0, null), 0.001)
        assertEquals(80.0, CardioCalc.restingKcalPerHour(80.0, 50.0), 0.001)
        assertEquals(80.0, CardioCalc.restingKcalPerHour(80.0, 300.0), 0.001)
        // Same weight, taller body: a slightly higher base burn.
        assertTrue(CardioCalc.restingKcalPerHour(80.0, 190.0) > CardioCalc.restingKcalPerHour(80.0, 170.0))
        // 5 km in 30 min at 80 kg / 180 cm: 11 MET * 70.7 kcal/h * 0.5 h.
        assertEquals(388.9, CardioCalc.estimateKcal(80.0, 1_800_000L, 5.0, "Run", 180.0)!!, 0.5)
    }

    @Test
    fun computesBmiFromWeightAndHeight() {
        assertEquals(24.7, CardioCalc.bmi(80.0, 180.0)!!, 0.05)
        assertNull(CardioCalc.bmi(null, 180.0))
        assertNull(CardioCalc.bmi(80.0, 80.0))
    }
}

class CheckupCadenceTest {
    private val day = 86_400_000L

    @Test
    fun dueAfterCadenceSinceLastCheckup() {
        val list = listOf(Checkup(createdAt = 10 * day))
        assertFalse(CheckupCadence.isDue(list, 30, lastNotifiedAt = 0L, now = 20 * day))
        assertTrue(CheckupCadence.isDue(list, 30, lastNotifiedAt = 0L, now = 41 * day))
        // Already notified for this period.
        assertFalse(CheckupCadence.isDue(list, 30, lastNotifiedAt = 41 * day, now = 45 * day))
        // A newer check-up resets the clock.
        val newer = list + Checkup(createdAt = 50 * day)
        assertFalse(CheckupCadence.isDue(newer, 30, lastNotifiedAt = 41 * day, now = 60 * day))
        assertTrue(CheckupCadence.isDue(newer, 30, lastNotifiedAt = 41 * day, now = 81 * day))
        // Ignoring a reminder does not silence the next one: it repeats after another interval.
        assertTrue(CheckupCadence.isDue(list, 30, lastNotifiedAt = 41 * day, now = 71 * day))
        assertFalse(CheckupCadence.isDue(list, 30, lastNotifiedAt = 41 * day, now = 70 * day))
    }

    @Test
    fun withNoCheckupsItCountsFromWhenTheReminderWasSetUp() {
        assertFalse(CheckupCadence.isDue(emptyList(), 30, 0L, 100 * day, startedAt = 0L))
        assertFalse(CheckupCadence.isDue(emptyList(), 30, 0L, 20 * day, startedAt = 1 * day))
        assertTrue(CheckupCadence.isDue(emptyList(), 30, 0L, 40 * day, startedAt = 1 * day))
        assertFalse(CheckupCadence.isDue(emptyList(), 30, 35 * day, 40 * day, startedAt = 1 * day))
    }
}
