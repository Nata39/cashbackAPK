package ru.nata.cashback.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.YearMonth
import java.time.ZoneId

class CashbackWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) = refresh(context)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) = refresh(context)

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_REFRESH, ACTION_MONTH_CHANGED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_LOCALE_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED -> refresh(context)
            else -> super.onReceive(context, intent)
        }
    }

    private fun refresh(context: Context) {
        val pending = goAsync()
        scope.launch {
            try {
                updateMutex.withLock {
                    val manager = AppWidgetManager.getInstance(context)
                    val ids = manager.getAppWidgetIds(ComponentName(context, CashbackWidgetProvider::class.java))
                    if (ids.isEmpty()) { cancelMonthAlarm(context); return@launch }
                    val content = WidgetContent.read(context)
                    ids.forEach { id ->
                        manager.updateAppWidget(id, WidgetViews.create(context, id, content))
                    }
                    if (android.os.Build.VERSION.SDK_INT < 31) {
                        @Suppress("DEPRECATION")
                        manager.notifyAppWidgetViewDataChanged(ids, ru.nata.cashback.R.id.widget_list)
                    }
                    scheduleMonthAlarm(context)
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                android.util.Log.w("CashbackWidget", "Widget update failed: ${e.javaClass.simpleName}")
            } finally { pending.finish() }
        }
    }

    override fun onDisabled(context: Context) = cancelMonthAlarm(context)

    companion object {
        const val ACTION_REFRESH = "ru.nata.cashback.widget.REFRESH"
        const val ACTION_MONTH_CHANGED = "ru.nata.cashback.widget.MONTH_CHANGED"
        const val ACTION_OPEN_SUMMARY = "ru.nata.cashback.widget.OPEN_SUMMARY"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val updateMutex = Mutex()

        /** Called after a successful database commit; a widget failure must never undo saved data. */
        fun requestRefresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            if (manager.getAppWidgetIds(ComponentName(context, CashbackWidgetProvider::class.java)).isNotEmpty()) {
                context.sendBroadcast(Intent(context, CashbackWidgetProvider::class.java).setAction(ACTION_REFRESH))
            }
        }

        internal fun nextMonthRefreshMillis(now: java.time.ZonedDateTime): Long =
            YearMonth.from(now).plusMonths(1).atDay(1).atStartOfDay(now.zone).toInstant().toEpochMilli()

        private fun alarmIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(context, 0,
            Intent(context, CashbackWidgetProvider::class.java).setAction(ACTION_MONTH_CHANGED),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        private fun scheduleMonthAlarm(context: Context) {
            // Inexact, non-waking alarm: no exact-alarm permission and no permanent background service.
            val at = nextMonthRefreshMillis(java.time.ZonedDateTime.now(ZoneId.systemDefault()))
            context.getSystemService(AlarmManager::class.java).set(AlarmManager.RTC, at, alarmIntent(context))
        }

        private fun cancelMonthAlarm(context: Context) {
            context.getSystemService(AlarmManager::class.java).cancel(alarmIntent(context))
        }
    }
}
