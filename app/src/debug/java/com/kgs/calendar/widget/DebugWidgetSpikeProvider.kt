package com.kgs.calendar.widget

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RemoteViews
import androidx.core.widget.RemoteViewsCompat
import com.kgs.calendar.R
import com.kgs.calendar.widget.render.bindNativeCard
import com.kgs.calendar.widget.render.nativeCardLayout

/** Exercises the production layouts in a real, recycling launcher list without modifying calendar data. */
class DebugWidgetSpikeProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id ->
            val views = RemoteViews(context.packageName, R.layout.debug_widget_spike)
            if (Build.VERSION.SDK_INT >= 31) {
                views.setColorInt(R.id.spike_title, "setTextColor", 0xFF17202A.toInt(), 0xFFE6EEF7.toInt())
                views.setColorInt(R.id.spike_clock, "setTextColor", 0xFF526173.toInt(), 0xFFD6E0EC.toInt())
            }
            val template = Intent(context, DebugWidgetSpikeProvider::class.java).setAction(TOGGLE)
            views.setPendingIntentTemplate(
                R.id.spike_list,
                PendingIntent.getBroadcast(context, id, template, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE),
            )
            val items = RemoteViewsCompat.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(7)
            repeat(16) { index ->
                val group = index % 4
                val priority = listOf(1, 2, 6, null)[group]
                val layout = nativeCardLayout(priority, true, (index / 4).toLong())
                val row = RemoteViews(context.packageName, layout)
                val color = listOf(0xFFD93025, 0xFFE7602A, 0xFF2E8FD8, 0xFF2563A8)[group].toInt()
                val label = listOf("P1 · Urgent", "P2 · Important", "P6 · Low", "Normal task")[group]
                row.bindNativeCard(layout, color, label, "Test row ${index + 1}", true, false, "○")
                row.setViewPadding(R.id.widget_native_row, context.dpToPx(6), context.dpToPx(5), context.dpToPx(6), context.dpToPx(5))
                val fill = Intent().putExtra("row", index)
                if (Build.VERSION.SDK_INT >= 31) {
                    row.setOnCheckedChangeResponse(R.id.widget_native_status, RemoteViews.RemoteResponse.fromFillInIntent(fill))
                } else {
                    row.setOnClickFillInIntent(R.id.widget_native_status, fill)
                }
                items.addItem(index.toLong(), row)
            }
            RemoteViewsCompat.setRemoteAdapter(context, views, id, R.id.spike_list, items.build())
            manager.updateAppWidget(id, views)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TOGGLE) return super.onReceive(context, intent)
        Log.d("KgsWidgetSpike", "row=${intent.getIntExtra("row", -1)} checked=${intent.getBooleanExtra(RemoteViews.EXTRA_CHECKED, false)}")
    }

    private companion object {
        const val TOGGLE = "com.kgs.calendar.widget.SPIKE_TOGGLE"
    }
}

/** Debug-only shortcut to the launcher's ordinary pin confirmation dialog. */
class WidgetTestActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val menu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 140, 32, 32)
        }
        val providers = mapOf("Widget spike" to DebugWidgetSpikeProvider::class.java) +
            KgsWidgetKind.entries.associate { it.name to it.providerClass }
        providers.forEach { (name, provider) ->
            menu.addView(Button(this).apply {
                text = "Pin $name"
                setOnClickListener {
                    AppWidgetManager.getInstance(context).requestPinAppWidget(ComponentName(context, provider), null, null)
                }
            })
        }
        setContentView(menu)
    }
}
