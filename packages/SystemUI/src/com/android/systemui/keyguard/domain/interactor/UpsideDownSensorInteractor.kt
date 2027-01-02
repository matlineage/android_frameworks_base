/*
 * Copyright (C) 2027 The LineageOS Project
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
 *
 */

package com.android.systemui.keyguard.domain.interactor

import android.content.Context
import android.view.DisplayInfo
import android.view.Surface
import com.android.systemui.biometrics.domain.interactor.FingerprintPropertyInteractor
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.display.domain.interactor.DisplayStateInteractor
import com.android.systemui.display.shared.model.DisplayRotation
import com.android.systemui.shade.ShadeDisplayAware
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

/**
 * Tells where the under-display fingerprint sensor is when the screen is turned upside down. It is
 * then at the top of the screen, where the lock screen normally has its clock. The camera is then at
 * the bottom.
 */
@SysUISingleton
class UpsideDownSensorInteractor
@Inject
constructor(
    @ShadeDisplayAware private val context: Context,
    private val fingerprintPropertyInteractor: FingerprintPropertyInteractor,
    displayStateInteractor: DisplayStateInteractor,
) {
    val rotation: StateFlow<DisplayRotation> = displayStateInteractor.currentRotation

    /** Whether the screen is upside down and has the sensor at the top. */
    fun isSensorAtTop(): Boolean = getSensorBottom() > 0

    /**
     * The distance in pixels between the top of the screen and the bottom of the sensor if the
     * screen is upside down, otherwise 0.
     */
    fun getSensorBottom(): Int {
        if (!fingerprintPropertyInteractor.isUdfps.value) return 0
        val displayInfo = DisplayInfo()
        if (!context.display.getDisplayInfo(displayInfo)) return 0
        if (displayInfo.rotation != Surface.ROTATION_180) return 0

        val location = fingerprintPropertyInteractor.sensorLocation.value
        val bottom = displayInfo.logicalHeight - (location.centerY - location.radius)
        // Nothing has to make place for a sensor that is in the lower half
        return if (bottom < displayInfo.logicalHeight / 2f) bottom.toInt() else 0
    }

    /**
     * The height in pixels that the camera covers at the bottom of the screen if the screen is
     * upside down, otherwise 0.
     */
    fun getCameraHeightAtBottom(): Int {
        val displayInfo = DisplayInfo()
        if (!context.display.getDisplayInfo(displayInfo)) return 0
        if (displayInfo.rotation != Surface.ROTATION_180) return 0
        // The cutout is always reported as if the camera was still at the top, see
        // DisplayCutout.getRotated()
        return displayInfo.displayCutout?.safeInsetTop ?: 0
    }
}
