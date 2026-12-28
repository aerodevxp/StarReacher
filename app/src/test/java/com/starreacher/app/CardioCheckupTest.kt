package com.starreacher.app

import com.starreacher.app.data.AppSettings
import com.starreacher.app.data.CardioCalc
import com.starreacher.app.data.Checkup
import com.starreacher.app.data.CheckupCadence
import com.starreacher.app.data.CheckupDeferral
import com.starreacher.app.data.CoachProfile
import com.starreacher.app.data.HealthCalc
import com.starreacher.app.data.RouteMath
import com.starreacher.app.data.TrackMath
import com.starreacher.app.data.TrackPoint
import com.starreacher.app.notify.CheckupReminder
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

class TrackMathTest {
    /** ~0.0009 degrees of latitude is about 100 m. */
    private val lat = 51.5
    private val lon = -0.12

    @Test
    fun haversineMatchesAKnownShortDistance() {
        // 0.009 degrees of latitude is ~1 km.
        val metres = TrackMath.haversineMetres(lat, lon, lat + 0.009, lon)
        assertEquals(1000.0, metres, 8.0)
        assertEquals(0.0, TrackMath.haversineMetres(lat, lon, lat, lon), 0.001)
    }

    @Test
    fun firstFixOnlyAnchors() {
        val d = TrackMath.decide(0.0, 0.0, 0L, lat, lon, 10_000L, 5.0)
        assertEquals(0.0, d.addMetres, 0.0001)
        assertTrue(d.moveAnchor)
    }

    @Test
    fun rejectsInaccurateFixesAndJitter() {
        // Accuracy worse than 60 m: ignored and the anchor stays put.
        val bad = TrackMath.decide(lat, lon, 1_000L, lat + 0.001, lon, 5_000L, 120.0)
        assertEquals(0.0, bad.addMetres, 0.0001)
        assertFalse(bad.moveAnchor)

        // Less than 3 m of movement: jitter, not distance, and the anchor does not creep.
        val jitter = TrackMath.decide(lat, lon, 1_000L, lat + 0.00001, lon, 3_000L, 5.0)
        assertEquals(0.0, jitter.addMetres, 0.0001)
        assertFalse(jitter.moveAnchor)

        // A newer fix must actually be newer.
        val stale = TrackMath.decide(lat, lon, 5_000L, lat + 0.001, lon, 5_000L, 5.0)
        assertEquals(0.0, stale.addMetres, 0.0001)
    }

    @Test
    fun acceptsARunnableStep() {
        // ~0.0009 deg latitude is ~100 m; over 20 s that is 5 m/s.
        val d = TrackMath.decide(lat, lon, 1_000L, lat + 0.0009, lon, 21_000L, 5.0)
        assertEquals(100.0, d.addMetres, 1.5)
        assertTrue(d.moveAnchor)
    }

    @Test
    fun longGapOrImpossibleJumpReanchorsWithoutAdding() {
        // 90 s gap: restart the track at the new point.
        val gap = TrackMath.decide(lat, lon, 1_000L, lat + 0.001, lon, 91_000L, 5.0)
        assertEquals(0.0, gap.addMetres, 0.0001)
        assertTrue(gap.moveAnchor)

        // 500 m in 2 s is 250 m/s: a jump, not a run.
        val jump = TrackMath.decide(lat, lon, 1_000L, lat + 0.0045, lon, 3_000L, 5.0)
        assertEquals(0.0, jump.addMetres, 0.0001)
        assertTrue(jump.moveAnchor)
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

class RouteMathTest {
    @Test
    fun appendSkipsDuplicatesAndAppendsRealMoves() {
        var points = RouteMath.append(emptyList(), 40.0, -74.0, 1_000L)
        assertEquals(1, points.size)
        // Same spot again: dropped.
        points = RouteMath.append(points, 40.0, -74.0, 2_000L)
        assertEquals(1, points.size)
        // A real move is kept.
        points = RouteMath.append(points, 40.001, -74.0, 3_000L)
        assertEquals(2, points.size)
        assertEquals(3_000L, points.last().at)
    }

    @Test
    fun appendCapsTheNumberOfPoints() {
        var points = emptyList<TrackPoint>()
        for (i in 0 until RouteMath.MAX_POINTS + 50) {
            points = RouteMath.append(points, 40.0 + i * 0.0001, -74.0, i.toLong())
        }
        assertEquals(RouteMath.MAX_POINTS, points.size)
        // The oldest points were dropped, the newest kept.
        assertEquals((RouteMath.MAX_POINTS + 49).toLong(), points.last().at)
    }

    @Test
    fun projectFitsTheRouteIntoSixteenSquareWithNorthUp() {
        // Going north: later points should have smaller y (higher on screen).
        val points = listOf(
            TrackPoint(lat = 40.000, lon = 0.0, at = 1),
            TrackPoint(lat = 40.010, lon = 0.0, at = 2),
        )
        val projected = RouteMath.project(points)
        assertEquals(2, projected.size)
        assertEquals(0.0f, projected[0].x, 0.001f)
        assertEquals(1.0f, projected[0].y, 0.001f)
        assertEquals(0.0f, projected[1].x, 0.001f)
        assertEquals(0.0f, projected[1].y, 0.001f)
    }

    @Test
    fun projectShrinksLongitudeByLatitudeAndSurvivesASinglePoint() {
        // At 60 N a degree of longitude is about half a degree of latitude.
        val points = listOf(
            TrackPoint(lat = 60.0, lon = 0.0, at = 1),
            TrackPoint(lat = 60.0, lon = 0.01, at = 2),
        )
        val projected = RouteMath.project(points)
        // The route is mostly east-west, so it spans the full width and ~0 height.
        assertEquals(0.0f, projected[0].x, 0.001f)
        assertEquals(1.0f, projected[1].x, 0.001f)
        assertTrue(RouteMath.project(emptyList()).isEmpty())
        val single = RouteMath.project(listOf(TrackPoint(1.0, 2.0, 3)))
        assertEquals(0.5f, single[0].x, 0.0001f)
        assertEquals(0.5f, single[0].y, 0.0001f)
    }
}

class CheckupNudgeTest {
    private val day = 86_400_000L
    private val now = 1_700_000_000_000L

    private fun settings(
        enabled: Boolean = true,
        everyDays: Int = 30,
        nudgeDayKey: String = "",
        startedAt: Long = now - 60 * day,
    ) = AppSettings(
        checkupReminderEnabled = enabled,
        checkupReminderEveryDays = everyDays,
        checkupNudgeDayKey = nudgeDayKey,
        checkupReminderStartedAt = startedAt,
    )

    @Test
    fun dueDayKeyOnlyFiresOncePerDayAndNotWhenHandled() {
        val old = listOf(Checkup(createdAt = now - 60 * day))
        val today = CheckupCadence.dayKey(now)

        // Overdue and nothing handled today: due.
        assertEquals(today, CheckupReminder.dueDayKey(settings(), old, emptyList(), now))
        // Already fired today: no second start (the re-post keeps it alive instead).
        assertNull(CheckupReminder.dueDayKey(settings(nudgeDayKey = today), old, emptyList(), now))
        // Logged a check-up today: clear.
        val logged = old + Checkup(createdAt = now)
        assertNull(CheckupReminder.dueDayKey(settings(), logged, emptyList(), now))
        // Gave a reason today: clear.
        val deferred = listOf(CheckupDeferral(dayKey = today, reason = "travelling", at = now))
        assertNull(CheckupReminder.dueDayKey(settings(), old, deferred, now))
        // Reminders off: clear.
        assertNull(CheckupReminder.dueDayKey(settings(enabled = false), old, emptyList(), now))
        // Not overdue yet: clear.
        val fresh = listOf(Checkup(createdAt = now - 5 * day))
        assertNull(CheckupReminder.dueDayKey(settings(), fresh, emptyList(), now))
    }

    @Test
    fun activeDayTracksTheNudgeUntilHandled() {
        val old = listOf(Checkup(createdAt = now - 60 * day))
        val today = CheckupCadence.dayKey(now)

        // No nudge set for today.
        assertNull(CheckupCadence.activeNudgeDay(settings(), old, emptyList(), now))
        // Set for today: active.
        assertEquals(today, CheckupCadence.activeNudgeDay(settings(nudgeDayKey = today), old, emptyList(), now))
        // Set for a different day: stale, not active.
        assertEquals(null, CheckupCadence.activeNudgeDay(settings(nudgeDayKey = "2000-01-01"), old, emptyList(), now))
        // Logging a check-up or giving a reason clears it.
        assertNull(
            CheckupCadence.activeNudgeDay(
                settings(nudgeDayKey = today),
                old + Checkup(createdAt = now),
                emptyList(),
                now,
            ),
        )
        assertNull(
            CheckupCadence.activeNudgeDay(
                settings(nudgeDayKey = today),
                old,
                listOf(CheckupDeferral(dayKey = today, reason = "travelling", at = now)),
                now,
            ),
        )
    }

    @Test
    fun overdueIgnoresTheLastNudgeSoIgnoringItStaysOverdue() {
        val old = listOf(Checkup(createdAt = now - 60 * day))
        assertTrue(CheckupCadence.overdue(old, 30, now))
        assertFalse(CheckupCadence.overdue(listOf(Checkup(createdAt = now - 10 * day)), 30, now))
        // No check-ups: counts from when reminders started.
        assertTrue(CheckupCadence.overdue(emptyList(), 30, now, startedAt = now - 40 * day))
        assertFalse(CheckupCadence.overdue(emptyList(), 30, now, startedAt = now - 5 * day))
        assertFalse(CheckupCadence.overdue(emptyList(), 30, now, startedAt = 0L))
    }
}
