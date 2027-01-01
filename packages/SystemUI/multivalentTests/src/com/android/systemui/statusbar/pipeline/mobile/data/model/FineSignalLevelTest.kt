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

package com.android.systemui.statusbar.pipeline.mobile.data.model

import android.telephony.CellInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class FineSignalLevelTest : SysuiTestCase() {
    private val lte = SignalThresholds().lte

    private fun lteFineLevel(dbm: Int, level: Int = lte.count { dbm >= it }) =
        fineLevel(dbm, level, minDbm = -140, lte)

    @Test
    fun everyThresholdIsTheStartOfABar() {
        assertThat(lte.map { lteFineLevel(it) }).containsExactly(63, 127, 191, 255).inOrder()
    }

    @Test
    fun risesWithTheSignal() {
        val levels = (-140..-44).map { lteFineLevel(it) }
        assertThat(levels).isInOrder()
        assertThat(levels.first()).isEqualTo(0)
        assertThat(levels.last()).isEqualTo(MAX_FINE_LEVEL)
    }

    @Test
    fun staysWithinTheLevel() {
        for (level in 0..3) {
            for (dbm in -140..-44) {
                assertThat(lteFineLevel(dbm, level))
                    .isIn(levelToFineLevel(level) until levelToFineLevel(level + 1))
            }
        }
    }

    @Test
    fun unknownStrength_usesTheLevel() {
        assertThat(lteFineLevel(CellInfo.UNAVAILABLE, level = 2)).isEqualTo(127)
    }
}
