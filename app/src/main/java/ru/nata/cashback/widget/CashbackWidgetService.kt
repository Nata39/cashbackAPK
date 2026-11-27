package ru.nata.cashback.widget

import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import ru.nata.cashback.core.WidgetLine

/** Collection adapter only for Android 8–11. Android 12+ receives the collection directly. */
class CashbackWidgetService : RemoteViewsService() {
    companion object { internal const val EXTRA_TEXT_SIZE = "text_size_sp" }
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = object : RemoteViewsFactory {
        @Volatile private var rows: List<WidgetLine> = emptyList()
        override fun onCreate() = Unit
        override fun onDataSetChanged() { rows = runBlocking(Dispatchers.IO) { WidgetContent.read(applicationContext).summary.lines } }
        override fun onDestroy() { rows = emptyList() }
        override fun getCount(): Int = rows.size
        override fun getViewAt(position: Int): RemoteViews? = rows.getOrNull(position)?.let {
            WidgetViews.row(applicationContext, it, intent.getFloatExtra(EXTRA_TEXT_SIZE, WidgetSizing.MIN_SP))
        }
        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount(): Int = 1
        override fun getItemId(position: Int): Long = rows.getOrNull(position)?.let { WidgetViews.stableId(it.categoryId) } ?: 0L
        override fun hasStableIds(): Boolean = true
    }
}
