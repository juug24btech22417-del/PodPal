package com.podpal.service

import com.podpal.core.Battery
import com.podpal.core.PodState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryAlertTrackerTest {

    private fun state(
        left: Battery = Battery(80, false),
        right: Battery = Battery(80, false),
        caseBattery: Battery = Battery(80, false),
    ) = PodState(
        modelId = 0x0E20,
        modelName = "AirPods Pro",
        left = left,
        right = right,
        caseBattery = caseBattery,
        primaryIsLeft = true,
        leftInEar = true,
        rightInEar = true,
        lidOpen = false,
        address = "AA:BB:CC:DD:EE:FF",
        rssi = -50,
        updatedAt = 1_000L,
    )

    @Test
    fun triggersLowBatteryAt20ForPodsAndCaseWhenDischarging() {
        val tracker = BatteryAlertTracker()

        val first = tracker.evaluateLowBattery(
            state(left = Battery(20, false), right = Battery(50, false), caseBattery = Battery(60, false)),
            nowMs = 1_000L,
        )
        assertEquals(listOf(BatteryAlertTracker.LowItem("Left AirPod", 20)), first)

        // Repeated reading within cooldown does not re-trigger
        val repeat = tracker.evaluateLowBattery(
            state(left = Battery(19, false), right = Battery(50, false), caseBattery = Battery(60, false)),
            nowMs = 2_000L,
        )
        assertTrue(repeat.isEmpty())

        // Case reaching 20% shortly after still triggers independently
        val caseDrop = tracker.evaluateLowBattery(
            state(left = Battery(19, false), right = Battery(50, false), caseBattery = Battery(20, false)),
            nowMs = 3_000L,
        )
        assertEquals(listOf(BatteryAlertTracker.LowItem("Charging case", 20)), caseDrop)
    }

    @Test
    fun ignoresLowBatteryWhileCharging() {
        val tracker = BatteryAlertTracker()
        val chargingLow = tracker.evaluateLowBattery(
            state(left = Battery(12, true), right = Battery(15, true), caseBattery = Battery(10, true)),
            nowMs = 1_000L,
        )
        assertTrue(chargingLow.isEmpty())
    }

    @Test
    fun triggersCaseFullOnceWhenChargingReaches100() {
        val tracker = BatteryAlertTracker()

        assertFalse(tracker.evaluateCaseFull(state(caseBattery = Battery(99, true))))
        assertTrue(tracker.evaluateCaseFull(state(caseBattery = Battery(100, true))))
        // Subsequent 100% packets do not re-trigger
        assertFalse(tracker.evaluateCaseFull(state(caseBattery = Battery(100, true))))
        // Unplugging resets so next full charge triggers again
        assertFalse(tracker.evaluateCaseFull(state(caseBattery = Battery(100, false))))
        assertTrue(tracker.evaluateCaseFull(state(caseBattery = Battery(100, true))))
    }

    @Test
    fun triggersHeadphonesAlertForAirPodsMax() {
        val tracker = BatteryAlertTracker()
        val maxState = state(
            left = Battery(20, false),
            right = Battery(20, false),
            caseBattery = Battery(null, false),
        ).copy(modelId = 0x0A20, modelName = "AirPods Max")

        val items = tracker.evaluateLowBattery(maxState, nowMs = 1_000L)
        assertEquals(listOf(BatteryAlertTracker.LowItem("Headphones", 20)), items)
    }

    @Test
    fun respectsCustomLowBatteryThreshold() {
        val tracker = BatteryAlertTracker()
        val at25 = state(left = Battery(25, false), right = Battery(60, false), caseBattery = Battery(70, false))

        assertTrue(tracker.evaluateLowBattery(at25, nowMs = 1_000L, threshold = 20).isEmpty())
        assertEquals(
            listOf(BatteryAlertTracker.LowItem("Left AirPod", 25)),
            tracker.evaluateLowBattery(at25, nowMs = 2_000L, threshold = 25),
        )
    }
}
