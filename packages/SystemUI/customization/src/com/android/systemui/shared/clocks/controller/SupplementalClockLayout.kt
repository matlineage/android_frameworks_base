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

import android.view.View
import androidx.constraintlayout.widget.ConstraintSet

/** A clock view controller that contributes extra views to the clock face layout. */
interface SupplementalClockLayout {
    val supplementalViews: List<View>
    fun applySupplementalConstraints(
        constraints: ConstraintSet,
        clockView: View,
        isPreview: Boolean = false,
    )
}
