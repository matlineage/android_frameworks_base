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

package com.android.systemui.shared.clocks.controller

import android.database.ContentObserver
import android.graphics.Typeface
import android.icu.util.TimeZone
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintSet
import com.android.systemui.customization.R as CustomR
import com.android.systemui.customization.clocks.R as ClocksR
import com.android.systemui.plugins.keyguard.VPointF
import com.android.systemui.plugins.keyguard.VRect
import com.android.systemui.plugins.keyguard.data.model.AlarmData
import com.android.systemui.plugins.keyguard.data.model.WeatherData
import com.android.systemui.plugins.keyguard.data.model.ZenData
import com.android.systemui.plugins.keyguard.ui.clocks.ClockAnimations
import com.android.systemui.plugins.keyguard.ui.clocks.ClockAxisStyle
import com.android.systemui.plugins.keyguard.ui.clocks.ClockEvents
import com.android.systemui.plugins.keyguard.ui.clocks.ClockFaceConfig
import com.android.systemui.plugins.keyguard.ui.clocks.ClockFaceEvents
import com.android.systemui.plugins.keyguard.ui.clocks.ClockPositionAnimationArgs
import com.android.systemui.plugins.keyguard.ui.clocks.ThemeConfig
import com.android.systemui.plugins.keyguard.ui.clocks.TimeFormatKind
import com.android.systemui.shared.clocks.FlexClockContext
import com.android.systemui.shared.clocks.view.FlexClockViewGroup
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

private data class WorldClockCity(
    val name: String,
    val timeZoneId: String,
)

class WorldClockFlexViewGroupController(
    private val clockCtx: FlexClockContext,
    private val inner: FlexClockViewController = FlexClockViewGroupController(clockCtx),
) : FlexClockViewController, SupplementalClockLayout {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val bgExecutor = Executors.newSingleThreadExecutor()

    private val content =
        LinearLayout(clockCtx.context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams =
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER,
                )
        }

    private val container =
        object : FrameLayout(clockCtx.context) {
            override fun setLayoutParams(params: ViewGroup.LayoutParams?) {
                if (params != null && params.height == ViewGroup.LayoutParams.MATCH_PARENT) {
                    params.height = ViewGroup.LayoutParams.WRAP_CONTENT
                }
                super.setLayoutParams(params)
            }
        }.apply {
            layoutParams =
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            addView(content)
        }

    private val worldClockList =
        LinearLayout(clockCtx.context).apply {
            id = ClocksR.id.lockscreen_world_clock_rows
            orientation = LinearLayout.VERTICAL
            layoutParams =
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            visibility = View.GONE
        }

    private var cities: List<WorldClockCity> = emptyList()
    private var currentFormatKind: TimeFormatKind = TimeFormatKind.HALF_DAY
    private var currentColor: Int = android.graphics.Color.WHITE
    private var registeredObserver = false

    private val cityObserver =
        object : ContentObserver(mainHandler) {
            override fun onChange(selfChange: Boolean) {
                refreshCities()
            }
        }

    override val view: View = container
    val innerClockView: FlexClockViewGroup?
        get() = inner.view as? FlexClockViewGroup
    val worldClockRowsView: View = worldClockList

    override val supplementalViews: List<View>
        get() = listOf(worldClockList)

    override fun applySupplementalConstraints(
        constraints: ConstraintSet,
        clockView: View,
        isPreview: Boolean,
    ) {
        if (worldClockList.id == View.NO_ID) {
            worldClockList.id = View.generateViewId()
        }
        constraints.constrainWidth(worldClockList.id, 0)
        constraints.constrainHeight(worldClockList.id, ConstraintSet.WRAP_CONTENT)
        constraints.connect(
            worldClockList.id,
            ConstraintSet.START,
            ConstraintSet.PARENT_ID,
            ConstraintSet.START,
            clockCtx.resources.getDimensionPixelSize(
                com.android.systemui.customization.clocks.R.dimen.clock_padding_start
            ),
        )
        constraints.connect(
            worldClockList.id,
            ConstraintSet.END,
            ConstraintSet.PARENT_ID,
            ConstraintSet.END,
            clockCtx.resources.getDimensionPixelSize(
                com.android.systemui.customization.clocks.R.dimen.clock_padding_start
            ),
        )
        var anchorId = 0
        if (!isPreview) {
            for (name in arrayOf("keyguard_slice_view", "bc_smartspace_view", "date_smartspace_view")) {
                var id = 0
                for (pkg in arrayOf(clockCtx.context.packageName, "com.android.systemui.shared", "com.android.systemui")) {
                    id = clockCtx.resources.getIdentifier(name, "id", pkg)
                    if (id != 0) break
                }
                if (id != 0) {
                    try {
                        if (constraints.getVisibility(id) != ConstraintSet.GONE) {
                            anchorId = id
                            break
                        } else if (anchorId == 0) {
                            anchorId = id
                        }
                    } catch (_: Exception) {
                        if (anchorId == 0) anchorId = id
                    }
                }
            }
        }
        val topMargin =
            clockCtx.resources.getDimensionPixelSize(
                com.android.systemui.customization.clocks.R.dimen.world_clock_list_top_margin
            )
        if (anchorId != 0) {
            constraints.connect(
                worldClockList.id,
                ConstraintSet.TOP,
                anchorId,
                ConstraintSet.BOTTOM,
                topMargin,
            )
            constraints.setGoneMargin(
                worldClockList.id,
                ConstraintSet.TOP,
                clockCtx.resources.getDimensionPixelSize(
                    com.android.systemui.customization.clocks.R.dimen.small_clock_height
                ),
            )
        } else {
            constraints.connect(
                worldClockList.id,
                ConstraintSet.TOP,
                clockView.id,
                ConstraintSet.BOTTOM,
                topMargin,
            )
        }
    }

    override var onViewBoundsChanged: ((com.android.systemui.plugins.keyguard.VRectF) -> Unit)?
        get() = inner.onViewBoundsChanged
        set(value) {
            inner.onViewBoundsChanged = value
        }

    override var onViewMaxSizeChanged: ((VPointF) -> Unit)?
        get() = inner.onViewMaxSizeChanged
        set(value) {
            inner.onViewMaxSizeChanged = value
        }

    init {
        content.addView(
            inner.view,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { gravity = Gravity.CENTER_HORIZONTAL },
        )

        val attachListener =
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    registerObserver()
                    refreshCities()
                }

                override fun onViewDetachedFromWindow(v: View) {
                    unregisterObserver()
                }
            }
        container.addOnAttachStateChangeListener(attachListener)
        if (container.isAttachedToWindow) {
            attachListener.onViewAttachedToWindow(container)
        }
    }

    private fun registerObserver() {
        if (registeredObserver) return
        val uri = selectedCitiesUri() ?: return
        try {
            clockCtx.context.contentResolver.registerContentObserver(uri, false, cityObserver)
            registeredObserver = true
        } catch (_: Exception) {
        }
    }

    private fun unregisterObserver() {
        if (!registeredObserver) return
        try {
            clockCtx.context.contentResolver.unregisterContentObserver(cityObserver)
        } catch (_: Exception) {
        }
        registeredObserver = false
    }

    private fun selectedCitiesUri(): Uri? {
        return Uri.parse("content://com.android.deskclock.worldclock/selected_cities")
    }

    private fun refreshCities() {
        val uri = selectedCitiesUri() ?: return
        bgExecutor.execute {
            val loaded = mutableListOf<WorldClockCity>()
            try {
                clockCtx.context.contentResolver.query(
                    uri,
                    arrayOf("name", "timezone"),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex("name")
                    val tzIdx = cursor.getColumnIndex("timezone")
                    while (cursor.moveToNext()) {
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                        val tz = if (tzIdx >= 0) cursor.getString(tzIdx) else null
                        if (!name.isNullOrEmpty() && !tz.isNullOrEmpty()) {
                            loaded.add(WorldClockCity(name, tz))
                        }
                    }
                }
            } catch (_: Exception) {
            }
            mainHandler.post {
                if (cities != loaded) {
                    cities = loaded
                    rebuildRows()
                } else {
                    updateRowFormats()
                }
            }
        }
    }

    private fun rebuildRows() {
        worldClockList.removeAllViews()
        if (cities.isEmpty()) {
            worldClockList.visibility = View.GONE
            worldClockList.setPadding(0, 0, 0, 0)
            return
        }
        worldClockList.visibility = View.VISIBLE
        worldClockList.setPadding(0, 0, 0, 0)
        val context = clockCtx.context
        val density = context.resources.displayMetrics
        val rowPaddingBottom =
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 6f, density).toInt()
        val timeMarginEnd =
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 12f, density).toInt()

        val is24 = currentFormatKind == TimeFormatKind.FULL_DAY
        val timeSizePx =
            context.resources.getDimension(
                if (is24) ClocksR.dimen.world_clock_time_text_size_24h
                else ClocksR.dimen.world_clock_time_text_size_12h
            )
        val labelSizePx = context.resources.getDimension(ClocksR.dimen.world_clock_label_text_size)
        val timeColor = currentColor
        val labelColor = currentColor

        cities.forEach { city ->
            val row =
                LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams =
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ).apply { bottomMargin = rowPaddingBottom }
                }

            val timeView =
                TextClock(context).apply {
                    format12Hour = "h:mm"
                    format24Hour = "HH:mm"
                    timeZone = city.timeZoneId
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, timeSizePx)
                    setTextColor(timeColor)
                    includeFontPadding = false
                    typeface = Typeface.DEFAULT
                    layoutParams =
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ).apply { marginEnd = timeMarginEnd }
                }

            val textColumn =
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.START
                    layoutParams =
                        LinearLayout.LayoutParams(
                            0,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            1f,
                        )
                }

            val cityName =
                TextView(context).apply {
                    text = city.name
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, labelSizePx)
                    setTextColor(labelColor)
                    includeFontPadding = false
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    gravity = Gravity.START
                    layoutParams =
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        )
                }

            val dateView =
                TextView(context).apply {
                    tag = city.timeZoneId
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, labelSizePx)
                    setTextColor(labelColor)
                    includeFontPadding = false
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    gravity = Gravity.START
                    layoutParams =
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        )
                }

            textColumn.addView(cityName)
            textColumn.addView(dateView)
            row.addView(timeView)
            row.addView(textColumn)
            worldClockList.addView(row)
        }
        updateDateTexts()
        updateRowFormats()
    }

    private fun updateDateTexts() {
        for (i in 0 until worldClockList.childCount) {
            val row = worldClockList.getChildAt(i) as? LinearLayout ?: continue
            val textColumn = row.getChildAt(1) as? LinearLayout ?: continue
            val dateView = textColumn.getChildAt(1) as? TextView ?: continue
            val tzId = dateView.tag as? String ?: continue
            try {
                val tz = java.util.TimeZone.getTimeZone(tzId)
                val fmt = SimpleDateFormat("EEE, MMM d", Locale.getDefault())
                fmt.timeZone = tz
                dateView.text = fmt.format(Date())
            } catch (_: Exception) {
            }
        }
    }

    private fun updateRowFormats() {
        val is24 = currentFormatKind == TimeFormatKind.FULL_DAY
        val timeSizePx =
            clockCtx.context.resources.getDimension(
                if (is24) ClocksR.dimen.world_clock_time_text_size_24h
                else ClocksR.dimen.world_clock_time_text_size_12h
            )
        for (i in 0 until worldClockList.childCount) {
            val row = worldClockList.getChildAt(i) as? LinearLayout ?: continue
            val timeView = row.getChildAt(0) as? TextClock ?: continue
            timeView.setTextSize(TypedValue.COMPLEX_UNIT_PX, timeSizePx)
        }
        updateDateTexts()
    }

    override val events =
        object : ClockEvents {
            override fun onTimeZoneChanged(timeZone: TimeZone) {
                inner.events.onTimeZoneChanged(timeZone)
                updateDateTexts()
            }

            override fun onTimeFormatChanged(formatKind: TimeFormatKind) {
                currentFormatKind = formatKind
                inner.events.onTimeFormatChanged(formatKind)
                updateRowFormats()
            }

            override fun onLocaleChanged(locale: Locale) {
                inner.events.onLocaleChanged(locale)
                rebuildRows()
            }

            override fun onWeatherDataChanged(data: WeatherData) {
                inner.events.onWeatherDataChanged(data)
            }

            override fun onAlarmDataChanged(data: AlarmData) {
                inner.events.onAlarmDataChanged(data)
            }

            override fun onZenDataChanged(data: ZenData) {
                inner.events.onZenDataChanged(data)
            }
        }

    override val animations =
        object : ClockAnimations {
            override fun enter() {
                inner.animations.enter()
            }

            override fun doze(fraction: Float) {
                inner.animations.doze(fraction)
            }

            override fun fold(fraction: Float) {
                inner.animations.fold(fraction)
            }

            override fun charge() {
                inner.animations.charge()
            }

            override fun onPickerCarouselSwiping(swipingFraction: Float) {
                inner.animations.onPickerCarouselSwiping(swipingFraction)
            }

            override fun onPositionAnimated(args: ClockPositionAnimationArgs) {
                inner.animations.onPositionAnimated(args)
            }

            override fun onFidgetTap(x: Float, y: Float) {
                inner.animations.onFidgetTap(x, y)
            }

            override fun onFontAxesChanged(style: ClockAxisStyle) {
                inner.animations.onFontAxesChanged(style)
            }
        }

    override val faceEvents =
        object : ClockFaceEvents {
            override fun onTimeTick() {
                inner.faceEvents.onTimeTick()
                updateDateTexts()
            }

            override fun onThemeChanged(theme: ThemeConfig) {
                inner.faceEvents.onThemeChanged(theme)
                val color = theme.getDefaultColor(clockCtx.context)
                currentColor = color
                for (i in 0 until worldClockList.childCount) {
                    val row = worldClockList.getChildAt(i) as? LinearLayout ?: continue
                    val timeView = row.getChildAt(0) as? TextClock ?: continue
                    timeView.setTextColor(color)
                    val textColumn = row.getChildAt(1) as? LinearLayout ?: continue
                    for (j in 0 until textColumn.childCount) {
                        (textColumn.getChildAt(j) as? TextView)?.setTextColor(color)
                    }
                }
            }

            override fun onFontSettingChanged(fontSizePx: Float) {
                inner.faceEvents.onFontSettingChanged(fontSizePx)
            }

            override fun onTargetRegionChanged(targetRegion: VRect) {
                inner.faceEvents.onTargetRegionChanged(targetRegion)
            }

            override fun onSecondaryDisplayChanged(onSecondaryDisplay: Boolean) {
                inner.faceEvents.onSecondaryDisplayChanged(onSecondaryDisplay)
            }
        }

    override val config: ClockFaceConfig
        get() = inner.config
}
