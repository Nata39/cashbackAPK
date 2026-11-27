package ru.nata.cashback.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.util.SizeF
import android.util.TypedValue
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.StyleSpan
import android.widget.RemoteViews
import ru.nata.cashback.MainActivity
import ru.nata.cashback.R
import ru.nata.cashback.CategoryIcons
import ru.nata.cashback.core.WidgetLine
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

internal object WidgetViews {
    fun create(context: Context, widgetId: Int, content: WidgetContent): RemoteViews {
        val options = AppWidgetManager.getInstance(context).getAppWidgetOptions(widgetId)
        val portrait = SizeF(options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 280).toFloat(),
            options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 450).toFloat())
        val landscape = SizeF(options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, portrait.width.toInt()).toFloat(),
            options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, portrait.height.toInt()).toFloat())
        if (Build.VERSION.SDK_INT >= 31) {
            @Suppress("DEPRECATION")
            val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                ?.filter { it.width > 0 && it.height > 0 }?.distinct()?.takeIf { it.isNotEmpty() && it.size <= 16 }
                ?: listOf(portrait, landscape).distinct()
            return RemoteViews(sizes.associateWith { createForSize(context, widgetId, content, it) })
        }
        return RemoteViews(createForSize(context, widgetId, content, landscape), createForSize(context, widgetId, content, portrait))
    }

    internal fun createForSize(context: Context, widgetId: Int, content: WidgetContent, size: SizeF): RemoteViews {
        val rows = content.summary.lines
        val textSize = WidgetSizing.textSize(context, rows, size)
        val views = RemoteViews(context.packageName, R.layout.cashback_widget)
        val label = YearMonth.parse(content.summary.month).format(DateTimeFormatter.ofPattern("LLLL yyyy", Locale.forLanguageTag("ru")))
        views.setTextViewText(R.id.widget_title, "Кэшбэк · $label")
        views.setTextViewText(R.id.widget_empty, if (content.failed) "Не удалось прочитать данные. Нажмите, чтобы открыть приложение."
            else "Кэшбэк на этот месяц ещё не выбран. Нажмите, чтобы открыть приложение.")
        views.setEmptyView(R.id.widget_list, R.id.widget_empty)
        val open = Intent(context, MainActivity::class.java).setAction(CashbackWidgetProvider.ACTION_OPEN_SUMMARY)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val headerOpen = PendingIntent.getActivity(context, widgetId, Intent(open).setData(Uri.parse("cashback://widget/$widgetId/header")),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        views.setOnClickPendingIntent(R.id.widget_title, headerOpen)
        views.setOnClickPendingIntent(R.id.widget_empty, headerOpen)
        val template = PendingIntent.getActivity(context, widgetId, Intent(open).setData(Uri.parse("cashback://widget/$widgetId/list")),
            PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        views.setPendingIntentTemplate(R.id.widget_list, template)
        val refresh = PendingIntent.getBroadcast(context, widgetId,
            Intent(context, CashbackWidgetProvider::class.java).setAction(CashbackWidgetProvider.ACTION_REFRESH)
                .setData(Uri.parse("cashback://widget/$widgetId/refresh")),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        views.setOnClickPendingIntent(R.id.widget_refresh, refresh)

        if (Build.VERSION.SDK_INT >= 31) {
            val items = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(1)
            rows.forEach { items.addItem(stableId(it.categoryId), row(context, it, textSize)) }
            views.setRemoteAdapter(R.id.widget_list, items.build())
        } else {
            @Suppress("DEPRECATION")
            views.setRemoteAdapter(R.id.widget_list, Intent(context, CashbackWidgetService::class.java)
                .putExtra(CashbackWidgetService.EXTRA_TEXT_SIZE, textSize)
                .setData(Uri.parse("cashback://widget/$widgetId/adapter/$textSize")))
        }
        return views
    }

    fun row(context: Context, line: WidgetLine, textSize: Float = WidgetSizing.MIN_SP): RemoteViews = RemoteViews(context.packageName, R.layout.cashback_widget_row).apply {
        setImageViewResource(R.id.widget_row_icon, CategoryIcons.drawable(line.icon))
        setTextViewText(R.id.widget_row_text, text(line))
        setTextViewTextSize(R.id.widget_row_text, TypedValue.COMPLEX_UNIT_SP, textSize)
        setOnClickFillInIntent(R.id.widget_row, Intent())
    }

    internal fun text(line: WidgetLine): CharSequence {
        val text = SpannableStringBuilder("${line.categoryName} — ")
        line.banks.forEachIndexed { index, bank ->
            if (index > 0) text.append(" · ")
            text.append(bank.name).append(" ")
            val start = text.length
            text.append(bank.percent.value.replace('.', ',')).append("%")
            if (bank.best) text.setSpan(StyleSpan(Typeface.BOLD), start, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return text
    }

    fun stableId(id: String): Long = ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest(id.toByteArray(Charsets.UTF_8))).long
}
