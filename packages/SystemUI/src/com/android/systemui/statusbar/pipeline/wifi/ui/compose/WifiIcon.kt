/*
 * Copyright (C) 2026 The Android Open Source Project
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

package com.android.systemui.statusbar.pipeline.wifi.ui.compose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.android.systemui.res.R
import com.android.systemui.statusbar.core.NewStatusBarIcons
import com.android.systemui.statusbar.pipeline.shared.ui.composable.ActivityIndicators
import com.android.systemui.statusbar.shared.ui.compose.StatusBarIcon
import com.android.systemui.statusbar.systemstatusicons.ui.viewmodel.SystemStatusIconViewModel

/** Composable for displaying a wifi icon. */
@Composable
fun WifiIcon(viewModel: SystemStatusIconViewModel.Wifi, modifier: Modifier = Modifier) {
    val icon = viewModel.icon ?: return
    Box(modifier = modifier) {
        if (viewModel.isActivityContainerVisible) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column {
                    ActivityIndicators(
                        isActivityInVisible = viewModel.isActivityInVisible,
                        isActivityOutVisible = viewModel.isActivityOutVisible,
                        color = LocalContentColor.current,
                    )
                }
                WifiSignal(viewModel, icon)
            }
        } else {
            WifiSignal(viewModel, icon)
        }
    }
}

@Composable
private fun WifiSignal(viewModel: SystemStatusIconViewModel.Wifi, icon: com.android.systemui.common.shared.model.Icon) {
    val fineLevel = viewModel.fineLevel
    if (fineLevel != null) {
        ContinuousWifiIcon(
            fineLevel = fineLevel,
            showExclamation = viewModel.showExclamation,
            color = LocalContentColor.current,
        )
    } else {
        StatusBarIcon(icon = icon)
    }
}

@Composable
private fun ContinuousWifiIcon(
    fineLevel: Int,
    showExclamation: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val iconHeight = dimensionResource(R.dimen.status_bar_composable_icon_height_sp)
    val iconWidth =
        if (NewStatusBarIcons.isEnabled) iconHeight * (17f / 12.58f) else iconHeight
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(
        modifier.width(iconWidth).height(iconHeight).graphicsLayer {
            compositingStrategy = CompositingStrategy.Offscreen
        }
    ) {
        scale(if (rtl) -1f else 1f, 1f) {
            val left = 0f
            val right = size.width
            val top = 0f
            val bottom = size.height
            val midX = (left + right) / 2f
            val inactiveColor = color.copy(alpha = .3f)
            // Fan shape matching original WiFi icon proportions.
            val w = right - left
            val h = bottom - top
            fun x(f: Float) = left + w * f
            fun y(f: Float) = top + h * f
            val path =
                Path().apply {
                    moveTo(x(0.5f), y(1.0f))
                    lineTo(x(0f), y(0.27f))
                    cubicTo(x(0.124f), y(0.10f), x(0.302f), y(0f), x(0.5f), y(0f))
                    cubicTo(x(0.698f), y(0f), x(0.876f), y(0.10f), x(1f), y(0.27f))
                    close()
                }
            drawPath(path = path, color = inactiveColor)
            val fraction = (fineLevel / 255f).coerceIn(0f, 1f)
            if (fraction > 0f) {
                val dy = h * (1f - fraction)
                val fillPath =
                    Path().apply {
                        moveTo(x(0f), y(0.27f) + dy)
                        cubicTo(x(0.124f), y(0.10f) + dy, x(0.302f), y(0f) + dy, x(0.5f), y(0f) + dy)
                        cubicTo(x(0.698f), y(0f) + dy, x(0.876f), y(0.10f) + dy, x(1f), y(0.27f) + dy)
                        lineTo(right, bottom)
                        lineTo(left, bottom)
                        close()
                    }
                clipPath(fillPath) {
                    drawPath(path = path, color = color)
                }
            }
            if (showExclamation) {
                drawWifiExclamation(color)
            }
        }
    }
}

private fun DrawScope.drawWifiExclamation(color: Color) {
    val exclamationDiameterPx = 1.5.sp.toPx()
    val exclamationRadiusPx = exclamationDiameterPx / 2
    val exclamationHeightPx = 4.5.sp.toPx()
    val exclamationVerticalSpacingPx = 1.sp.toPx()
    val exclamationTotalHeight =
        exclamationHeightPx + exclamationVerticalSpacingPx + exclamationDiameterPx
    val exclamationHorizontalOffsetPx = 1.sp.toPx()

    val cx = size.width - exclamationHorizontalOffsetPx
    val exclamationDotCenterY = size.height - exclamationRadiusPx
    val exclamationMarkTop = size.height - exclamationTotalHeight
    val cutoutCenterY = size.height - exclamationTotalHeight / 2f

    drawCircle(
        color = Color.Transparent,
        center = androidx.compose.ui.geometry.Offset(cx, cutoutCenterY),
        radius = 5.sp.toPx(),
        blendMode = BlendMode.SrcIn,
    )

    drawRoundRect(
        color = color,
        topLeft = androidx.compose.ui.geometry.Offset(
            cx - exclamationRadiusPx,
            exclamationMarkTop,
        ),
        size = androidx.compose.ui.geometry.Size(exclamationDiameterPx, exclamationHeightPx),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(exclamationRadiusPx),
    )
    drawCircle(
        color = color,
        center = androidx.compose.ui.geometry.Offset(cx, exclamationDotCenterY),
        radius = exclamationRadiusPx,
    )
}
