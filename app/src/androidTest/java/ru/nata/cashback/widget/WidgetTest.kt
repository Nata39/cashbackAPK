package ru.nata.cashback.widget

import android.content.Context
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.Build
import android.content.res.Configuration
import android.util.SizeF
import android.text.Spanned
import android.text.style.StyleSpan
import android.view.View
import android.widget.FrameLayout
import android.widget.ListView
import android.widget.ImageView
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import ru.nata.cashback.CashbackDb
import ru.nata.cashback.R
import ru.nata.cashback.Store
import ru.nata.cashback.core.*
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(AndroidJUnit4::class)
class WidgetTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private fun summary(count: Int): WidgetSummary = WidgetSummary("2026-11", (0 until count).map {
        WidgetLine("c$it", "Категория $it", CategoryIcon.CARD, listOf(WidgetBank("Альфа", Percent.parse("5")!!, true), WidgetBank("Райф", Percent.parse("1.5")!!, false)))
    })
    private fun host(id: Int, content: WidgetContent, size: SizeF? = null, ctx: Context = context): AppWidgetHostView {
        val provider = ComponentName(ctx, CashbackWidgetProvider::class.java)
        val info = AppWidgetManager.getInstance(ctx).installedProviders.single { it.provider == provider }
        return AppWidgetHostView(ctx).apply {
            setAppWidget(id, info)
            setPadding(0, 0, 0, 0)
            updateAppWidget(if (size == null) WidgetViews.create(ctx, id, content) else WidgetViews.createForSize(ctx, id, content, size))
        }
    }

    private fun layout(view: View, size: SizeF, ctx: Context = context) {
        val density = ctx.resources.displayMetrics.density
        val width = (size.width * density).toInt()
        val height = (size.height * density).toInt()
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, width, height)
    }

    @Test fun twentyRowsGrowToUseAvailableHeightAndResizeWithoutClipping() {
        assumeTrue(Build.VERSION.SDK_INT >= 31)
        instrumentation.runOnMainSync {
            val content = WidgetContent(summary(20))
            val large = SizeF(360f, 650f)
            val view = host(74, content, large)
            layout(view, large)
            val list = view.findViewById<ListView>(R.id.widget_list)
            val first = list.getChildAt(0).findViewById<TextView>(R.id.widget_row_text)
            assertTrue("Spare space must enlarge the text", first.textSize > 12f * context.resources.displayMetrics.scaledDensity)
            assertEquals(19, list.lastVisiblePosition)
            assertFalse("The enlarged list must still fit", list.canScrollVertically(1))
            val bottom = list.getChildAt(list.childCount - 1).bottom
            assertTrue("Rows must fill most of the list", bottom > list.height * 0.8f)
            assertTrue("Last row must be fully visible", bottom <= list.height)
            val small = SizeF(180f, 180f)
            view.updateAppWidget(WidgetViews.createForSize(context, 74, content, small))
            layout(view, small)
            assertTrue(list.canScrollVertically(1))
            val smaller = list.getChildAt(0).findViewById<TextView>(R.id.widget_row_text)
            assertEquals(12f * context.resources.displayMetrics.scaledDensity, smaller.textSize, 0.5f)
        }
    }

    @Test fun sizingRespectsLongBankRowsAndLargeSystemFonts() {
        assumeTrue(Build.VERSION.SDK_INT >= 31)
        instrumentation.runOnMainSync {
            val long = summary(20).let { it.copy(lines = it.lines.map { line -> line.copy(banks = line.banks + listOf(
                WidgetBank("Райффайзен", Percent.parse("1.5")!!, false), WidgetBank("Т-Банк", Percent.parse("1")!!, false))) }) }
            val size = SizeF(340f, 780f)
            val config = Configuration(context.resources.configuration).apply { fontScale = 1.5f }
            val scaled = context.createConfigurationContext(config)
            assertTrue(WidgetSizing.textSize(scaled, long.lines, size) <= WidgetSizing.textSize(context, long.lines, size))
            val view = host(75, WidgetContent(long), size, scaled)
            layout(view, size, scaled)
            val list = view.findViewById<ListView>(R.id.widget_list)
            val first = list.getChildAt(0).findViewById<TextView>(R.id.widget_row_text)
            assertTrue(first.lineCount > 1)
            assertNull(first.ellipsize)
            if (WidgetSizing.textSize(scaled, long.lines, size) > WidgetSizing.MIN_SP) {
                assertFalse(list.canScrollVertically(1))
                assertEquals(19, list.lastVisiblePosition)
            } else assertTrue(list.canScrollVertically(1))
            assertEquals(WidgetSizing.MAX_SP, WidgetSizing.textSize(context, summary(1).lines, size), 0f)
            assertEquals(WidgetSizing.MIN_SP, WidgetSizing.textSize(context, summary(120).lines, size), 0f)
        }
    }

    @Test fun modernRemoteViewsRenderAllRowsWrapAndScrollWithoutTruncation() {
        assumeTrue(Build.VERSION.SDK_INT >= 31)
        instrumentation.runOnMainSync {
            val container = FrameLayout(context)
            val view = host(71, WidgetContent(summary(120)))
            container.addView(view)
            fun layout() {
                container.forceLayout()
                container.measure(View.MeasureSpec.makeMeasureSpec(700, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(550, View.MeasureSpec.EXACTLY))
                container.layout(0, 0, 700, 550)
            }
            layout()
            val list = view.findViewById<ListView>(R.id.widget_list)
            assertEquals(120, list.count)
            assertTrue("The list must scroll at a compact size", list.canScrollVertically(1))
            val first = list.getChildAt(0).findViewById<TextView>(R.id.widget_row_text)
            assertEquals(summary(1).lines.single().text, first.text.toString())
            val icon = list.getChildAt(0).findViewById<ImageView>(R.id.widget_row_icon)
            assertNotNull(icon.drawable)
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, icon.importantForAccessibility)
            assertTrue("Icon column must leave space for text", icon.right < first.left)
            assertNull(first.ellipsize)
            assertEquals(Int.MAX_VALUE, first.maxLines)
            assertTrue((first.text as Spanned).getSpans(0, first.text.length, StyleSpan::class.java).isNotEmpty())
            list.setSelection(119)
            layout()
            assertEquals(119, list.lastVisiblePosition)
        }
    }

    @Test fun emptyAndErrorStatesUseCurrentMonthAndNoOldRows() {
        assumeTrue(Build.VERSION.SDK_INT >= 31)
        instrumentation.runOnMainSync {
            val view = host(72, WidgetContent(WidgetSummary("2027-01", emptyList())))
            assertEquals("Кэшбэк · январь 2027", view.findViewById<TextView>(R.id.widget_title).text.toString())
            assertEquals(0, view.findViewById<ListView>(R.id.widget_list).count)
            assertEquals(View.VISIBLE, view.findViewById<TextView>(R.id.widget_empty).visibility)
            val failed = host(73, WidgetContent(WidgetSummary("2027-01", emptyList()), true))
            assertTrue(failed.findViewById<TextView>(R.id.widget_empty).text.contains("Не удалось прочитать"))
        }
    }

    @Test fun refreshCallbackRunsOnlyAfterSuccessfulActiveCommitIncludingImport() = runBlocking {
        val name = "widget-test-${newId()}.db"
        val db = CashbackDb.open(context, name)
        var refreshes = 0
        try {
            val store = Store(db) { refreshes++ }
            val base = store.load()
            assertEquals(0, refreshes)
            val bank = base.banks.first()
            val category = base.categories.first()
            val offer = Offer(bankId = bank.id, month = "2027-01", name = "Тест", categoryIds = listOf(category.id),
                percent = Percent.parse("5"), availability = Availability.AVAILABLE, coverageConfirmed = true)
            store.update { Operations.saveOffer(it, offer).withConfig(MonthBank(bank.id, "2027-01", 1)) }
            assertEquals(0, refreshes)
            val active = store.update { Operations.activate(it, bank.id, "2027-01", setOf(offer.id), true) }
            assertEquals(1, refreshes)
            try { store.import("bad CSV"); fail("Bad import accepted") } catch (_: IllegalArgumentException) { }
            assertEquals(1, refreshes)
            assertEquals(active, store.load())
            store.import(Backup.export(base))
            assertEquals(2, refreshes)
            val failedWidget = Store(db) { error("Widget unavailable") }
            assertEquals(active, failedWidget.import(Backup.export(active)))
            assertEquals(active, store.load())
        } finally { db.close(); context.deleteDatabase(name) }
    }

    @Test fun monthAlarmUsesLocalCalendarAcrossNewYearAndTimeZones() {
        val now = ZonedDateTime.of(2026, 12, 31, 23, 59, 59, 0, ZoneId.of("Europe/Moscow"))
        val next = java.time.Instant.ofEpochMilli(CashbackWidgetProvider.nextMonthRefreshMillis(now)).atZone(now.zone)
        assertEquals(LocalDate.of(2027, 1, 1), next.toLocalDate())
        assertEquals(0, next.hour)
        assertTrue(next.isAfter(now))
        assertEquals(WidgetViews.stableId("category"), WidgetViews.stableId("category"))
        assertNotEquals(WidgetViews.stableId("category"), WidgetViews.stableId("other"))
    }
}
