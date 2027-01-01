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

import android.os.PersistableBundle
import android.telephony.CarrierConfigManager.KEY_5G_NR_SSRSRP_THRESHOLDS_INT_ARRAY
import android.telephony.CarrierConfigManager.KEY_GSM_RSSI_THRESHOLDS_INT_ARRAY
import android.telephony.CarrierConfigManager.KEY_LTE_RSRP_THRESHOLDS_INT_ARRAY
import android.telephony.CarrierConfigManager.KEY_WCDMA_RSCP_THRESHOLDS_INT_ARRAY
import android.telephony.CellInfo
import android.telephony.CellSignalStrength
import android.telephony.CellSignalStrengthCdma
import android.telephony.CellSignalStrengthGsm
import android.telephony.CellSignalStrengthLte
import android.telephony.CellSignalStrengthNr
import android.telephony.CellSignalStrengthTdscdma
import android.telephony.CellSignalStrengthWcdma
import android.telephony.SignalStrength

/** The highest fine level. Every bar of the regular icon is a quarter of it. */
const val MAX_FINE_LEVEL = 255
private const val MAX_LEVEL = 4

/** The signal strengths in dBm where the carrier wants the first to the fourth bar. */
data class SignalThresholds(
    val lte: List<Int> = listOf(-128, -118, -108, -98),
    val nr: List<Int> = listOf(-110, -90, -80, -65),
    val gsm: List<Int> = listOf(-107, -103, -97, -89),
    val wcdma: List<Int> = listOf(-115, -105, -95, -85),
) {
    companion object {
        fun from(config: PersistableBundle): SignalThresholds {
            val default = SignalThresholds()
            fun get(key: String, fallback: List<Int>) =
                config.getIntArray(key)?.toList()?.takeIf { it.size == MAX_LEVEL } ?: fallback
            return SignalThresholds(
                lte = get(KEY_LTE_RSRP_THRESHOLDS_INT_ARRAY, default.lte),
                nr = get(KEY_5G_NR_SSRSRP_THRESHOLDS_INT_ARRAY, default.nr),
                gsm = get(KEY_GSM_RSSI_THRESHOLDS_INT_ARRAY, default.gsm),
                wcdma = get(KEY_WCDMA_RSCP_THRESHOLDS_INT_ARRAY, default.wcdma),
            )
        }
    }
}

/** The fine level where the bar [level] begins. */
fun levelToFineLevel(level: Int): Int = level.coerceIn(0, MAX_LEVEL) * MAX_FINE_LEVEL / MAX_LEVEL

/** The fine level of the network that [SignalStrength.getLevel] is about. */
fun SignalStrength.toFineLevel(thresholds: SignalThresholds): Int {
    val valid = cellSignalStrengths.filter { it.isValid }
    val primary =
        PRIORITY.firstNotNullOfOrNull { type ->
            valid.firstOrNull { type.isInstance(it) && it.level == level }
        } ?: return levelToFineLevel(level)
    return primary.toFineLevel(thresholds)
}

fun CellSignalStrength.toFineLevel(thresholds: SignalThresholds): Int =
    when (this) {
        is CellSignalStrengthLte -> fineLevel(dbm, level, -140, thresholds.lte)
        is CellSignalStrengthNr -> fineLevel(dbm, level, -140, thresholds.nr)
        is CellSignalStrengthGsm -> fineLevel(dbm, level, -113, thresholds.gsm)
        is CellSignalStrengthCdma -> fineLevel(dbm, level, -120, CDMA_THRESHOLDS)
        else -> fineLevel(dbm, level, -120, thresholds.wcdma)
    }

/**
 * Interpolates between the [thresholds], where every threshold is the beginning of a bar.
 *
 * The result always stays within the bar [level]. A carrier can also use the signal quality for the
 * level, so that it does not follow from [dbm] alone.
 */
fun fineLevel(dbm: Int, level: Int, minDbm: Int, thresholds: List<Int>): Int {
    val lowest = levelToFineLevel(level)
    if (dbm == CellInfo.UNAVAILABLE || level >= MAX_LEVEL) return lowest
    val highest = levelToFineLevel(level + 1) - 1

    val bar = thresholds.count { dbm >= it }
    if (bar == MAX_LEVEL) return highest
    val start = if (bar == 0) minDbm else thresholds[bar - 1]
    val end = thresholds[bar]
    val fraction = if (end > start) (dbm - start).toFloat() / (end - start) else 0f
    val barStart = levelToFineLevel(bar)
    val fine = barStart + fraction * (levelToFineLevel(bar + 1) - barStart)
    return fine.toInt().coerceIn(lowest, highest)
}

// From CellSignalStrengthCdma, a carrier can't change these
private val CDMA_THRESHOLDS = listOf(-100, -95, -85, -75)

private val PRIORITY =
    listOf(
        CellSignalStrengthLte::class.java,
        CellSignalStrengthNr::class.java,
        CellSignalStrengthCdma::class.java,
        CellSignalStrengthTdscdma::class.java,
        CellSignalStrengthWcdma::class.java,
        CellSignalStrengthGsm::class.java,
    )
