package com.starreacher.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.starreacher.app.MainActivity
import com.starreacher.app.R
import com.starreacher.app.data.DietCalc
import com.starreacher.app.data.WeighInSeries
import com.starreacher.app.data.WorkoutStore
import com.starreacher.app.notify.HabitCadence
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Home-screen widget: today's calories against the target, the latest weigh-in and the next gym
 * reminder. Uses RemoteViews (no Glance) so it needs no extra dependency. Tapping it opens the app.
 */
class StarWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val store = WorkoutStore(app)
                val settings = store.settings()
                val diary = store.diary()
                val weighIns = store.weighIns()
                val checkups = store.checkups()
                val now = System.currentTimeMillis()

                val totals = DietCalc.totals(DietCalc.entriesOn(diary, now))
                val kcalText = if (settings.calorieTarget > 0) {
                    String.format(Locale.US, "%.0f / %d kcal", totals.kcal, settings.calorieTarget)
                } else {
                    String.format(Locale.US, "%.0f kcal today", totals.kcal)
                }
                val weightLbs = WeighInSeries.latestLbs(weighIns, checkups)
                val weightText = weightLbs?.let { String.format(Locale.US, "%.1f lbs", it) }
                    ?: "no weigh-in yet"
                val gymText = if (!settings.gymReminderEnabled) {
                    ""
                } else {
                    HabitCadence.nextGymAt(
                        now, settings.gymReminderDays, settings.gymReminderHour, settings.gymReminderMinute,
                    )?.let { at ->
                        val fmt = SimpleDateFormat("EEE HH:mm", Locale.getDefault())
                        "Next gym: ${fmt.format(Date(at))}"
                    }.orEmpty()
                }

                val views = RemoteViews(app.packageName, R.layout.widget_star).apply {
                    setTextViewText(R.id.widget_kcal, kcalText)
                    setTextViewText(R.id.widget_weight, weightText)
                    setTextViewText(R.id.widget_gym, gymText)
                    setOnClickPendingIntent(
                        R.id.widget_title,
                        openAppIntent(app),
                    )
                }
                appWidgetManager.updateAppWidget(appWidgetIds, views)
            } catch (_: Throwable) {
                // A widget refresh is best-effort.
            } finally {
                pending.finish()
            }
        }
    }

    private fun openAppIntent(context: Context): PendingIntent? {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return runCatching {
            PendingIntent.getActivity(
                context, 21, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }.getOrNull()
    }

    companion object {
        /** Asks the launcher to refresh every placed widget (called after data changes). */
        fun requestUpdate(context: Context) {
            runCatching {
                val app = context.applicationContext
                val manager = AppWidgetManager.getInstance(app) ?: return
                val component = ComponentName(app, StarWidgetProvider::class.java)
                val ids = manager.getAppWidgetIds(component)
                if (ids.isNotEmpty()) {
                    val intent = Intent(app, StarWidgetProvider::class.java).apply {
                        action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                    }
                    app.sendBroadcast(intent)
                }
            }
        }
    }
}
