/*
 * Copyright (C) 2024 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.shared.clocks.view

import android.animation.ArgbEvaluator
import android.annotation.SuppressLint
import android.content.Context
import android.database.ContentObserver
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.text.format.DateFormat
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintSet
import com.android.systemui.customization.clocks.R
import com.android.systemui.customization.clocks.view.DefaultClockFaceLayout
import com.android.systemui.plugins.keyguard.ui.clocks.ClockPreviewConfig
import com.android.systemui.plugins.keyguard.ui.clocks.ClockViewIds
import com.android.systemui.plugins.keyguard.ui.clocks.ThemeConfig
import com.android.systemui.plugins.keyguard.ui.clocks.TimeFormatKind
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors

/**
 * Shows the cities that are selected in the clock app, below the small lock screen clock.
 *
 * The lock screen layout owns the visibility and the alpha of this view, because it hides the view
 * together with the small clock. Without cities, or when turned off, the view is empty and has no
 * height.
 */
@SuppressLint("ViewConstructor")
class WorldClockView(context: Context) : LinearLayout(context) {
    private data class City(val name: String, val timeZone: String)

    private class Row(
        val time: TextView,
        val date: TextView,
        val timeFormat: SimpleDateFormat,
        val dateFormat: SimpleDateFormat,
    )

    private var cities = emptyList<City>()
    private var rows = emptyList<Row>()
    private var shownMinute = -1L

    private var formatKind = TimeFormatKind.getFromContext(context)
    private var locale = Locale.getDefault()
    private var lockscreenColor = Color.WHITE
    private var aodColor = Color.WHITE
    private var dozeFraction = 0f

    private val colorEvaluator = ArgbEvaluator()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val observer =
        object : ContentObserver(mainHandler) {
            override fun onChange(selfChange: Boolean) = loadCities()
        }

    init {
        id = R.id.lockscreen_world_clock_rows
        orientation = VERTICAL
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        observe(Settings.System.getUriFor(LOCKSCREEN_WORLD_CLOCK))
        observe(CITIES_URI)
        loadCities()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        context.contentResolver.unregisterContentObserver(observer)
    }

    private fun observe(uri: Uri) {
        try {
            context.contentResolver.registerContentObserver(uri, false, observer)
        } catch (e: SecurityException) {
            // Also thrown when the clock app is not installed
            Log.w(TAG, "Can't observe $uri", e)
        }
    }

    fun loadCities() {
        executor.execute {
            val loaded = if (isTurnedOn()) queryCities() else emptyList()
            mainHandler.post {
                if (loaded != cities) {
                    cities = loaded
                    rebuildRows()
                }
            }
        }
    }

    private fun isTurnedOn() =
        Settings.System.getInt(context.contentResolver, LOCKSCREEN_WORLD_CLOCK, 1) != 0

    private fun queryCities(): List<City> {
        val result = mutableListOf<City>()
        try {
            context.contentResolver
                .query(CITIES_URI, arrayOf(COLUMN_NAME, COLUMN_TIME_ZONE), null, null, null)
                ?.use { cursor ->
                    val name = cursor.getColumnIndexOrThrow(COLUMN_NAME)
                    val timeZone = cursor.getColumnIndexOrThrow(COLUMN_TIME_ZONE)
                    while (cursor.moveToNext()) {
                        result += City(cursor.getString(name), cursor.getString(timeZone))
                    }
                }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Can't read the cities of the clock app", e)
        }
        return result
    }

    fun onTimeFormatChanged(kind: TimeFormatKind) {
        if (formatKind == kind) return
        formatKind = kind
        rebuildRows()
    }

    fun onLocaleChanged(newLocale: Locale) {
        locale = newLocale
        rebuildRows()
    }

    fun onThemeChanged(theme: ThemeConfig) {
        lockscreenColor = theme.getDefaultColor(context)
        aodColor = theme.getAodColor(context)
        updateColor()
    }

    fun doze(fraction: Float) {
        dozeFraction = fraction
        updateColor()
    }

    private fun updateColor() {
        val color = colorEvaluator.evaluate(dozeFraction, lockscreenColor, aodColor) as Int
        forEachTextView(this) { it.setTextColor(color) }
    }

    private fun forEachTextView(parent: LinearLayout, block: (TextView) -> Unit) {
        for (i in 0 until parent.childCount) {
            when (val child = parent.getChildAt(i)) {
                is TextView -> block(child)
                is LinearLayout -> forEachTextView(child, block)
            }
        }
    }

    /** Called every second while the seconds are shown, so it only works once per minute. */
    fun onTimeTick() {
        val now = System.currentTimeMillis()
        val minute = now / MINUTE_MILLIS
        if (rows.isEmpty() || minute == shownMinute) return
        shownMinute = minute
        val date = Date(now)
        rows.forEach {
            it.time.text = it.timeFormat.format(date)
            it.date.text = it.dateFormat.format(date)
        }
    }

    private fun rebuildRows() {
        removeAllViews()
        rows = cities.map(::addRow)
        // No margin, because that would also take space without cities
        val top = if (rows.isEmpty()) 0 else px(R.dimen.world_clock_list_top_margin)
        setPaddingRelative(0, top, 0, 0)
        updateColor()
        shownMinute = -1
        onTimeTick()
    }

    private fun addRow(city: City): Row {
        val is24Hour = formatKind == TimeFormatKind.FULL_DAY
        val time =
            createText(
                if (is24Hour) R.dimen.world_clock_time_text_size_24h
                else R.dimen.world_clock_time_text_size_12h
            )
        val name = createText(R.dimen.world_clock_label_text_size).apply { text = city.name }
        val date = createText(R.dimen.world_clock_label_text_size)

        val labels =
            LinearLayout(context).apply {
                orientation = VERTICAL
                addView(name)
                addView(date)
            }
        val row =
            LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(
                    time,
                    LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                        marginEnd = px(R.dimen.world_clock_time_margin_end)
                    },
                )
                addView(labels, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            }
        addView(
            row,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = px(R.dimen.world_clock_row_margin_bottom)
            },
        )

        val zone = TimeZone.getTimeZone(city.timeZone)
        fun format(pattern: String) =
            SimpleDateFormat(pattern, locale).apply { this.timeZone = zone }
        return Row(
            time,
            date,
            format(if (is24Hour) "HH:mm" else "h:mm"),
            format(DateFormat.getBestDateTimePattern(locale, "EEEMMMd")),
        )
    }

    private fun createText(sizeRes: Int) =
        TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(sizeRes))
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

    private fun px(res: Int) = resources.getDimensionPixelSize(res)

    /** Layout of the small clock with the world clock as a second view. */
    class FaceLayout(clockView: View, worldClock: View) : DefaultClockFaceLayout(clockView) {
        override val views = listOf(clockView, worldClock)

        // The lock screen places both, the clock does not know the views around it
        override fun applyConstraints(constraints: ConstraintSet) = constraints

        override fun applyPreviewConstraints(
            clockPreviewConfig: ClockPreviewConfig,
            constraints: ConstraintSet,
        ): ConstraintSet =
            super.applyPreviewConstraints(clockPreviewConfig, constraints).also {
                placeBelow(
                    it,
                    ClockViewIds.LOCKSCREEN_CLOCK_VIEW_SMALL,
                    view.resources.getDimensionPixelSize(R.dimen.clock_padding_start),
                )
            }
    }

    companion object {
        private const val TAG = "WorldClockView"
        private const val MINUTE_MILLIS = 60_000L

        private const val LOCKSCREEN_WORLD_CLOCK = "lockscreen_world_clock"

        // WorldClockProvider in the clock app
        private val CITIES_URI =
            Uri.parse("content://com.android.deskclock.worldclock/selected_cities")
        private const val COLUMN_NAME = "name"
        private const val COLUMN_TIME_ZONE = "timezone"

        private val executor by lazy { Executors.newSingleThreadExecutor() }

        /** Places the world clock below the view with the id [anchorId]. */
        fun placeBelow(constraints: ConstraintSet, anchorId: Int, horizontalMargin: Int) {
            val id = R.id.lockscreen_world_clock_rows
            val parent = ConstraintSet.PARENT_ID
            constraints.apply {
                constrainWidth(id, ConstraintSet.MATCH_CONSTRAINT)
                constrainHeight(id, ConstraintSet.WRAP_CONTENT)
                connect(id, ConstraintSet.START, parent, ConstraintSet.START, horizontalMargin)
                connect(id, ConstraintSet.END, parent, ConstraintSet.END, horizontalMargin)
                connect(id, ConstraintSet.TOP, anchorId, ConstraintSet.BOTTOM)
            }
        }
    }
}
