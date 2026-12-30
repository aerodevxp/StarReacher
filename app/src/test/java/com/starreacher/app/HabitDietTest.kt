package com.starreacher.app

import com.starreacher.app.data.ActiveCardio
import com.starreacher.app.data.CardioCalc
import com.starreacher.app.data.CardioEntry
import com.starreacher.app.data.AppSettings
import com.starreacher.app.data.Checkup
import com.starreacher.app.data.DayLog
import com.starreacher.app.data.DiaryEntry
import com.starreacher.app.data.DietCalc
import com.starreacher.app.data.HistoryCalc
import com.starreacher.app.data.HistoryEntry
import com.starreacher.app.data.HistorySet
import com.starreacher.app.data.Food
import com.starreacher.app.data.ProgressPhoto
import com.starreacher.app.data.WeighIn
import com.starreacher.app.data.WeighInSeries
import com.starreacher.app.notify.DietReminder
import com.starreacher.app.notify.HabitCadence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class WeighInSeriesTest {
    private val day = 86_400_000L

    @Test
    fun rawPointsMergeWeighInsAndCheckupsOldestFirst() {
        val weighIns = listOf(
            WeighIn(at = 2 * day, weight = "180 lbs"),
            WeighIn(at = 4 * day, weight = "82 kg"),
        )
        val checkups = listOf(
            Checkup(createdAt = 1 * day, weight = "175 lbs"),
            Checkup(createdAt = 3 * day, weight = ""),
        )
        val pts = WeighInSeries.rawPoints(weighIns, checkups)
        // The blank check-up contributes nothing.
        assertEquals(listOf(1 * day, 2 * day, 4 * day), pts.map { it.first })
        assertEquals(175.0, pts[0].second, 0.1)
        assertEquals(180.0, pts[1].second, 0.1)
        assertEquals(180.78, pts[2].second, 0.2)
    }

    @Test
    fun pointsAttachTheNearestPhotoWithinTheWindow() {
        val weighIn = WeighIn(at = 10 * day, weight = "180 lbs")
        val near = ProgressPhoto(createdAt = 11 * day)
        val far = ProgressPhoto(createdAt = 25 * day)
        val points = WeighInSeries.points(listOf(weighIn), emptyList(), listOf(far, near))
        assertEquals(1, points.size)
        assertEquals(near.id, points.single().photo?.id)
    }

    @Test
    fun aPhotoOutsideTheWindowIsNotCorrelated() {
        val weighIn = WeighIn(at = 10 * day, weight = "180 lbs")
        val far = ProgressPhoto(createdAt = 25 * day)
        val points = WeighInSeries.points(listOf(weighIn), emptyList(), listOf(far))
        assertNull(points.single().photo)
        assertNull(WeighInSeries.nearestPhoto(10 * day, listOf(far), WeighInSeries.PHOTO_WINDOW_MS))
    }

    @Test
    fun latestAndDeltaComeFromTheSeries() {
        val weighIns = listOf(
            WeighIn(at = 1 * day, weight = "180 lbs"),
            WeighIn(at = 2 * day, weight = "178 lbs"),
        )
        assertEquals(178.0, WeighInSeries.latestLbs(weighIns, emptyList())!!, 0.01)
        assertEquals(-2.0, WeighInSeries.deltaLbs(weighIns, emptyList())!!, 0.01)
        assertNull(WeighInSeries.deltaLbs(weighIns.take(1), emptyList()))
        assertNull(WeighInSeries.latestLbs(emptyList(), emptyList()))
    }

    @Test
    fun weeklyAveragesBucketRecentWeights() {
        val now = 100 * day
        val weighIns = listOf(
            WeighIn(at = now - 1 * day, weight = "180 lbs"),
            WeighIn(at = now - 8 * day, weight = "170 lbs"),
        )
        val avg = WeighInSeries.weeklyAverages(weighIns, emptyList(), now, weeks = 3)
        // Oldest bucket first; the middle week has nothing so it is skipped.
        assertEquals(listOf(170.0, 180.0), avg.map { it.toDouble() })
        assertTrue(WeighInSeries.weeklyAverages(emptyList(), emptyList(), now).isEmpty())
    }
}

class DietCalcTest {
    private val day = 86_400_000L

    @Test
    fun scalesAFoodByServings() {
        val food = Food(name = "Oats", brand = "Bob", kcal = 150.0, proteinG = 6.0, carbsG = 27.0, fatG = 3.0)
        val entry = DietCalc.scale(food, 2.0)
        assertEquals(300.0, entry.kcal, 0.01)
        assertEquals(12.0, entry.proteinG, 0.01)
        assertEquals(54.0, entry.carbsG, 0.01)
        assertEquals(6.0, entry.fatG, 0.01)
        assertEquals("Oats · Bob", entry.name)
        assertEquals(1.0, DietCalc.scale(food, 1.0).servings, 0.001)
    }

    @Test
    fun entriesOnGroupsByCalendarDayAndTotalsAddUp() {
        val now = System.currentTimeMillis()
        val todayEntry = DiaryEntry(at = now, name = "Oats", kcal = 200.0, proteinG = 8.0)
        val oldEntry = DiaryEntry(at = now - 5 * day, name = "Pizza", kcal = 500.0)
        val on = DietCalc.entriesOn(listOf(oldEntry, todayEntry), now)
        assertEquals(listOf(todayEntry.id), on.map { it.id })
        val totals = DietCalc.totals(on)
        assertEquals(200.0, totals.kcal, 0.01)
        assertEquals(8.0, totals.proteinG, 0.01)
        assertEquals(1, totals.entries)
    }

    @Test
    fun suggestedTargetFollowsTheGoalText() {
        val maintain = DietCalc.suggestCalorieTarget(80.0, 180.0, "")!!
        val cut = DietCalc.suggestCalorieTarget(80.0, 180.0, "cut")!!
        val bulk = DietCalc.suggestCalorieTarget(80.0, 180.0, "bulk")!!
        assertTrue(cut < maintain)
        assertTrue(bulk > maintain)
        assertEquals(2545, maintain)
        assertNull(DietCalc.suggestCalorieTarget(null, 180.0, "cut"))
    }

    @Test
    fun recentFoodsKeepsTheLastFiveDistinctAndPrefersTheLibrary() {
        val now = System.currentTimeMillis()
        val oats = Food(id = "f1", name = "Oats", kcal = 150.0)
        val diary = listOf(
            DiaryEntry(at = now - 3 * day, foodId = "f2", name = "Pizza", kcal = 500.0),
            DiaryEntry(at = now - 2 * day, foodId = "f1", name = "Oats", kcal = 150.0),
            DiaryEntry(at = now - 1 * day, foodId = "f1", name = "Oats", kcal = 150.0),
            DiaryEntry(at = now, foodId = "gone", name = "Deleted bar", kcal = 200.0),
        )
        val recents = DietCalc.recentFoods(diary, listOf(oats), limit = 5)
        // Newest first, one entry per food: Deleted bar (diary snapshot), Oats (library copy),
        // Pizza (snapshot since it is not in the library).
        assertEquals(listOf("Deleted bar", "Oats", "Pizza"), recents.map { it.name })
        assertEquals(150.0, recents[1].kcal, 0.01)
        assertEquals("f1", recents[1].id)
    }

    @Test
    fun recentFoodsOnAnEmptyDiaryIsEmpty() {
        assertTrue(DietCalc.recentFoods(emptyList(), listOf(Food(name = "Oats"))).isEmpty())
    }

    @Test
    fun dedupeRemoteDropsHitsAlreadyInTheLibrary() {
        val local = listOf(Food(name = "Nutella", barcode = "3017620422003"))
        val remote = listOf(
            Food(name = "Nutella", barcode = "3017620422003"),
            Food(name = "nutella", barcode = "999"),
            Food(name = "Other", barcode = "555"),
        )
        val out = DietCalc.dedupeRemote(local, remote)
        assertEquals(1, out.size)
        assertEquals("Other", out[0].name)
        assertTrue(DietCalc.dedupeRemote(local, remote).none { it.barcode == "3017620422003" })
    }

    @Test
    fun parseNumberHandlesCommaDecimals() {
        assertEquals(1.5, DietCalc.parseNumber("1,5")!!, 0.001)
        assertEquals(250.0, DietCalc.parseNumber("250")!!, 0.001)
        assertNull(DietCalc.parseNumber(""))
        assertNull(DietCalc.parseNumber("n/a"))
    }

    @Test
    fun parseServingSplitsWeightFromVolume() {
        assertEquals(100.0 to 0.0, DietCalc.parseServing("100 g"))
        assertEquals(0.0 to 250.0, DietCalc.parseServing("250ml"))
        assertEquals(15.5 to 0.0, DietCalc.parseServing("15,5 g"))
        assertEquals(0.0 to 0.0, DietCalc.parseServing("1 serving"))
        assertEquals(0.0 to 0.0, DietCalc.parseServing(""))
    }

    @Test
    fun hasServingMeasureBlocksUnitLessLabels() {
        assertTrue(DietCalc.hasServingMeasure("100 g"))
        assertTrue(DietCalc.hasServingMeasure("200 ml"))
        assertFalse(DietCalc.hasServingMeasure("1 serving"))
        assertFalse(DietCalc.hasServingMeasure("1 bar"))
    }

    @Test
    fun servingsAndGramsConvertThroughTheServingWeight() {
        val food = Food(name = "Oats", servingLabel = "40 g", servingGrams = 40.0)
        assertEquals(80.0, DietCalc.servingsToGrams(food, 2.0), 0.001)
        assertEquals(1.5, DietCalc.gramsToServings(food, 60.0), 0.001)
        assertEquals(0.0, DietCalc.servingsToGrams(food, 0.0), 0.001)
        // No serving weight: conversion is disabled rather than dividing by zero.
        val bare = Food(name = "Mystery", servingGrams = 0.0)
        assertEquals(0.0, DietCalc.servingsToGrams(bare, 2.0), 0.001)
        assertEquals(0.0, DietCalc.gramsToServings(bare, 60.0), 0.001)
    }

    @Test
    fun scaleByGramsMapsGramsOntoServings() {
        val food = Food(name = "Oats", kcal = 150.0, servingGrams = 40.0)
        val entry = DietCalc.scaleByGrams(food, 80.0)
        assertEquals(2.0, entry.servings, 0.001)
        assertEquals(300.0, entry.kcal, 0.01)
        assertEquals(40.0, entry.servingGrams, 0.001)
    }

    @Test
    fun rescaleKeepsTheEntryAndScalesFromItsOwnSnapshot() {
        val entry = DietCalc.scale(
            Food(name = "Oats", kcal = 150.0, proteinG = 6.0, servingGrams = 40.0),
            1.0,
        )
        val doubled = DietCalc.rescale(entry, 2.0)
        assertEquals(entry.id, doubled.id)
        assertEquals(entry.at, doubled.at)
        assertEquals(2.0, doubled.servings, 0.001)
        assertEquals(300.0, doubled.kcal, 0.01)
        assertEquals(12.0, doubled.proteinG, 0.01)
        // Shrinking back works from the current value, not a cumulative mistake.
        val halved = DietCalc.rescale(doubled, 1.0)
        assertEquals(150.0, halved.kcal, 0.01)
        // A zero-servings entry still resolves a sensible base instead of dividing by zero.
        val weird = DietCalc.rescale(entry.copy(servings = 0.0), 2.0)
        assertEquals(300.0, weird.kcal, 0.01)
    }

    @Test
    fun entryGramsHelpersBridgeServingsAndWeight() {
        val entry = DiaryEntry(servings = 2.0, servingGrams = 40.0)
        assertEquals(80.0, DietCalc.entryGrams(entry, 2.0), 0.001)
        assertEquals(2.0, DietCalc.entryServingsForGrams(entry, 80.0), 0.001)
        val bare = DiaryEntry(servings = 2.0, servingGrams = 0.0)
        assertEquals(0.0, DietCalc.entryGrams(bare, 2.0), 0.001)
        assertEquals(0.0, DietCalc.entryServingsForGrams(bare, 80.0), 0.001)
    }

    @Test
    fun scaleSnapshotsTheServingMeasure() {
        val food = Food(
            name = "Cola",
            kcal = 42.0,
            servingLabel = "330 ml",
            volumeMl = 330.0,
        )
        val entry = DietCalc.scale(food, 1.0)
        assertEquals("330 ml", entry.servingLabel)
        assertEquals(330.0, entry.volumeMl, 0.001)
        assertEquals(0.0, entry.servingGrams, 0.001)
    }

    @Test
    fun calorieDeltasSubtractTheTargetPerDay() {
        val now = System.currentTimeMillis()
        val diary = listOf(
            DiaryEntry(at = now, kcal = 1800.0),
            DiaryEntry(at = now - day, kcal = 2500.0),
        )
        val deltas = DietCalc.calorieDeltas(diary, 2000)
        assertEquals(-200.0, deltas[DietCalc.dayKey(now)]!!, 0.01)
        assertEquals(500.0, deltas[DietCalc.dayKey(now - day)]!!, 0.01)
    }

    @Test
    fun heatBucketClassifiesDeficitAndSurplus() {
        assertEquals(0, DietCalc.heatBucket(null))
        assertEquals(0, DietCalc.heatBucket(0.0))
        assertEquals(1, DietCalc.heatBucket(-200.0))
        assertEquals(2, DietCalc.heatBucket(-700.0))
        assertEquals(3, DietCalc.heatBucket(200.0))
        assertEquals(4, DietCalc.heatBucket(700.0))
    }

    @Test
    fun shiftDayKeyMovesAcrossMonthAndYearBoundaries() {
        assertEquals("2026-01-01", DietCalc.shiftDayKey("2025-12-31", 1))
        assertEquals("2025-12-31", DietCalc.shiftDayKey("2026-01-01", -1))
        assertEquals("2026-03-01", DietCalc.shiftDayKey("2026-02-28", 1))
        assertEquals("not-a-day", DietCalc.shiftDayKey("not-a-day", 3))
    }

    @Test
    fun dayLabelNamesTodayYesterdayAndDates() {
        val now = 1_700_000_000_000L
        assertEquals("Today", DietCalc.dayLabel(DietCalc.dayKey(now), now))
        assertEquals("Yesterday", DietCalc.dayLabel(DietCalc.dayKey(now - day), now))
        val older = DietCalc.dayLabel(DietCalc.dayKey(now - 5 * day), now)
        assertTrue(older.contains(" "))
        assertEquals(older, DietCalc.formatDay(DietCalc.dayKey(now - 5 * day), "EEE, MMM d"))
    }

    @Test
    fun logTimestampPutsPastEntriesMiddayAndTodayAtNow() {
        val now = System.currentTimeMillis()
        assertEquals(now, DietCalc.logTimestamp(DietCalc.todayKey(), now))
        val pastKey = DietCalc.dayKey(now - 3 * day)
        val at = DietCalc.logTimestamp(pastKey, now)
        assertEquals(pastKey, DietCalc.dayKey(at))
        assertEquals(DietCalc.logTimestamp(pastKey, now), DietCalc.logTimestamp(pastKey, now))
    }

    @Test
    fun totalsByDayGroupsEntriesPerCalendarDay() {
        val now = System.currentTimeMillis()
        val diary = listOf(
            DiaryEntry(at = now, name = "Oats", kcal = 150.0, proteinG = 6.0, carbsG = 27.0, fatG = 3.0),
            DiaryEntry(at = now, name = "Eggs", kcal = 100.0, proteinG = 12.0, carbsG = 1.0, fatG = 7.0),
            DiaryEntry(at = now - day, name = "Pizza", kcal = 500.0, proteinG = 20.0),
        )
        val byDay = DietCalc.totalsByDay(diary)
        assertEquals(2, byDay.size)
        val todayTotals = byDay[DietCalc.dayKey(now)]!!
        assertEquals(250.0, todayTotals.kcal, 0.01)
        assertEquals(18.0, todayTotals.proteinG, 0.01)
        assertEquals(2, todayTotals.entries)
        val yesterdayTotals = byDay[DietCalc.dayKey(now - day)]!!
        assertEquals(500.0, yesterdayTotals.kcal, 0.01)
        assertTrue(DietCalc.totalsByDay(emptyList()).isEmpty())
    }

    @Test
    fun entryAndLoggedDayKeysSplitDiaryAndFlags() {
        val now = System.currentTimeMillis()
        val diary = listOf(
            DiaryEntry(at = now, kcal = 100.0),
            DiaryEntry(at = now - day, kcal = 200.0),
        )
        val keys = DietCalc.entryDayKeys(diary)
        assertEquals(setOf(DietCalc.dayKey(now), DietCalc.dayKey(now - day)), keys)
        val logs = listOf(
            DayLog(dayKey = DietCalc.dayKey(now), logged = true),
            DayLog(dayKey = DietCalc.dayKey(now - day), logged = false),
        )
        assertEquals(setOf(DietCalc.dayKey(now)), DietCalc.loggedDayKeys(logs))
    }

    @Test
    fun weekMonthAndYearKeysCoverTheirRanges() {
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2026)
            set(Calendar.MONTH, Calendar.FEBRUARY)
            set(Calendar.DAY_OF_MONTH, 15)
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val mid = cal.timeInMillis
        assertEquals(7, DietCalc.weekKeys(mid).size)
        assertEquals(28, DietCalc.monthKeys(mid).size)
        assertEquals(365, DietCalc.yearKeys(mid).size)
        assertTrue(DietCalc.monthKeys(mid).contains("2026-02-15"))
        assertEquals("2026-03-01", DietCalc.dayKeyPlus(mid, 14))
    }
}

class DietReminderTest {
    private val day = 86_400_000L

    @Test
    fun firesWhenEnabledAndNotLoggedToday() {
        val s = AppSettings(dietReminderEnabled = true)
        val now = System.currentTimeMillis()
        assertTrue(DietReminder.shouldFire(s, emptyList(), now))
        assertTrue(
            DietReminder.shouldFire(
                s,
                listOf(DayLog(dayKey = DietCalc.dayKey(now), logged = false)),
                now,
            ),
        )
    }

    @Test
    fun staysSilentWhenDisabledLoggedOrAlreadyNotifiedToday() {
        val now = System.currentTimeMillis()
        val today = DietCalc.dayKey(now)
        val off = AppSettings(dietReminderEnabled = false)
        assertFalse(DietReminder.shouldFire(off, emptyList(), now))

        val on = AppSettings(dietReminderEnabled = true)
        assertFalse(
            DietReminder.shouldFire(
                on,
                listOf(DayLog(dayKey = today, logged = true)),
                now,
            ),
        )
        assertFalse(DietReminder.shouldFire(on.copy(dietLastNotifiedDay = today), emptyList(), now))
    }

    @Test
    fun aLoggedYesterdayDoesNotSilenceToday() {
        val s = AppSettings(dietReminderEnabled = true)
        val now = System.currentTimeMillis()
        val yesterday = DietCalc.dayKey(now - day)
        assertTrue(
            DietReminder.shouldFire(
                s,
                listOf(DayLog(dayKey = yesterday, logged = true)),
                now,
            ),
        )
    }
}

class HabitCadenceTest {
    private val day = 86_400_000L

    @Test
    fun isoWeekdayStepsForwardByOneEachDay() {
        val now = System.currentTimeMillis()
        val first = HabitCadence.isoWeekday(now)
        assertTrue(first in 1..7)
        assertEquals(first % 7 + 1, HabitCadence.isoWeekday(now + day))
    }

    @Test
    fun nextGymAtPicksTheNextSelectedDayAtTheChosenTime() {
        val tenAm = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 26, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val now = tenAm.timeInMillis
        val weekday = HabitCadence.isoWeekday(now)

        val later = HabitCadence.nextGymAt(now, listOf(weekday), 18, 0)
        assertNotNull(later)
        assertTrue(later!! > now)
        assertEquals(weekday, HabitCadence.isoWeekday(later))

        val alreadyPast = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 20)
        }.timeInMillis
        val nextWeek = HabitCadence.nextGymAt(alreadyPast, listOf(weekday), 18, 0)!!
        assertEquals(weekday, HabitCadence.isoWeekday(nextWeek))
        assertTrue(nextWeek - alreadyPast > 6 * day)
    }

    @Test
    fun noSelectedDaysMeansEveryDay() {
        val now = System.currentTimeMillis()
        val at = HabitCadence.nextGymAt(now, emptyList(), 12, 30)
        assertNotNull(at)
        assertTrue(at!! > now)
        val cal = Calendar.getInstance().apply { timeInMillis = at }
        assertEquals(12, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, cal.get(Calendar.MINUTE))
    }

    @Test
    fun weighInReminderFollowsTheCadence() {
        val weighIns = listOf(WeighIn(at = 10 * day, weight = "180 lbs"))
        assertEquals(40 * day, HabitCadence.nextWeighInAt(weighIns, 30)!!)
        assertFalse(HabitCadence.isWeighInDue(weighIns, 30, lastNotifiedAt = 0L, now = 20 * day))
        assertTrue(HabitCadence.isWeighInDue(weighIns, 30, lastNotifiedAt = 0L, now = 41 * day))
        // Ignoring a reminder repeats it after another interval.
        assertTrue(HabitCadence.isWeighInDue(weighIns, 30, lastNotifiedAt = 41 * day, now = 71 * day))
        assertFalse(HabitCadence.isWeighInDue(weighIns, 30, lastNotifiedAt = 41 * day, now = 70 * day))
        // No weigh-ins yet: count from when reminders started.
        assertFalse(HabitCadence.isWeighInDue(emptyList(), 30, 0L, 20 * day, startedAt = 1 * day))
        assertTrue(HabitCadence.isWeighInDue(emptyList(), 30, 0L, 40 * day, startedAt = 1 * day))
        assertNull(HabitCadence.nextWeighInAt(emptyList(), 30))
    }
}


class CardioWeekTest {
    private val day = 86_400_000L

    private fun entry(at: Long, km: Double, kcal: Double = 0.0) =
        CardioEntry(startedAt = at, finishedAt = at + 30 * 60_000L, distanceKm = km, calories = kcal)

    @Test
    fun weekTotalsOnlyCountsTheCurrentIsoWeek() {
        val now = System.currentTimeMillis()
        val entries = listOf(
            entry(now, 5.0, 400.0),
            entry(now - 8 * day, 10.0, 800.0),
        )
        val (km, kcal) = CardioCalc.weekTotals(entries, now)
        assertTrue(km >= 5.0 && km <= 15.0)
        assertTrue(kcal > 0.0)
        // An entry two weeks out is never in this week.
        val onlyOld = listOf(entry(now - 30 * day, 10.0, 800.0))
        val (oldKm, oldKcal) = CardioCalc.weekTotals(onlyOld, now)
        assertEquals(0.0, oldKm, 0.001)
        assertEquals(0.0, oldKcal, 0.001)
    }

    @Test
    fun pausedRunDoesNotCountThePausedStretch() {
        val start = 1_000_000L
        val active = ActiveCardio(startedAt = start, kind = "Run")
        assertEquals(60_000L, active.elapsedMs(start + 60_000L))
        val paused = active.copy(pausedAt = start + 10_000L)
        assertTrue(paused.isPaused)
        // Time passing while paused changes nothing.
        assertEquals(10_000L, paused.elapsedMs(start + 500_000L))
        val resumed = paused.copy(pausedAt = 0L, pausedMs = 50_000L)
        assertEquals(10_000L, resumed.elapsedMs(start + 60_000L))
        assertEquals(20_000L, resumed.elapsedMs(start + 70_000L))
    }
}


class HistoryStatsTest {
    private fun entry(at: Long, weight: String, reps: String, pr: Boolean = false) =
        HistoryEntry(
            id = "e$at",
            startedAt = at - 30 * 60_000L,
            finishedAt = at,
            sets = listOf(HistorySet(exerciseName = "Squat", weight = weight, reps = reps, isPr = pr)),
        )

    @Test
    fun totalsAddUpVolumeAndPrs() {
        val now = System.currentTimeMillis()
        val list = listOf(
            entry(now, "225", "5", pr = true),
            entry(now - 10L * 24 * 60 * 60 * 1000, "185", "5"),
        )
        assertEquals(2, HistoryCalc.Stats.totalWorkouts(list))
        assertEquals(1, HistoryCalc.Stats.totalPrs(list))
        // (225*5) + (185*5) = 2050
        assertEquals(2050.0, HistoryCalc.Stats.totalVolume(list), 0.5)
        assertEquals(2050.0 / 2, HistoryCalc.Stats.averageVolume(list), 0.5)
    }

    @Test
    fun thisWeekCountsOnlyTheCurrentIsoWeek() {
        val now = System.currentTimeMillis()
        val list = listOf(
            entry(now, "225", "5"),
            entry(now - 30L * 24 * 60 * 60 * 1000, "185", "5"),
        )
        val week = HistoryCalc.Stats.workoutsThisWeek(list, now)
        assertTrue(week >= 1 && week <= 2)
        val oldOnly = listOf(entry(now - 30L * 24 * 60 * 60 * 1000, "185", "5"))
        assertEquals(0, HistoryCalc.Stats.workoutsThisWeek(oldOnly, now))
        assertEquals(0.0, HistoryCalc.Stats.volumeThisWeek(oldOnly, now), 0.01)
    }
}
