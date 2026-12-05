package com.aqaraassistant.app.automation

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object AutomationEvaluator {

    fun weekdayIso(today: LocalDate = LocalDate.now(ZoneId.systemDefault())): Int =
        when (today.dayOfWeek) {
            DayOfWeek.MONDAY -> 1
            DayOfWeek.TUESDAY -> 2
            DayOfWeek.WEDNESDAY -> 3
            DayOfWeek.THURSDAY -> 4
            DayOfWeek.FRIDAY -> 5
            DayOfWeek.SATURDAY -> 6
            DayOfWeek.SUNDAY -> 7
        }

    fun constraintsMet(rule: LocalAutomationRule, now: ZonedDateTime = ZonedDateTime.now()): Boolean {
        val conditions = AutomationRuleCompat.resolvedConditions(rule)
        val stateOnly = conditions.filter {
            it.kind == AutomationConditionKind.TIME_WINDOW || it.kind == AutomationConditionKind.WEEKDAY
        }
        if (stateOnly.isNotEmpty()) {
            val results = stateOnly.map { conditionStateMet(it, now, AutomationStateContext(null, false)) }
            return when (rule.constraintLogic) {
                AutomationConstraintLogic.AND -> results.all { it }
                AutomationConstraintLogic.OR -> results.any { it }
            }
        }
        if (rule.constraints.isEmpty()) return true
        val results = rule.constraints.map { constraintSatisfied(it, now) }
        return when (rule.constraintLogic) {
            AutomationConstraintLogic.AND -> results.all { it }
            AutomationConstraintLogic.OR -> results.any { it }
        }
    }

    fun conditionStateMet(
        c: AutomationCondition,
        now: ZonedDateTime,
        state: AutomationStateContext,
    ): Boolean = when (c.kind) {
        AutomationConditionKind.TIME_WINDOW -> {
            val tw = c.timeWindow ?: return true
            timeWithinWindow(
                now.toLocalTime(),
                java.time.LocalTime.of(tw.startHour.coerceIn(0, 23), tw.startMinute.coerceIn(0, 59)),
                java.time.LocalTime.of(tw.endHour.coerceIn(0, 23), tw.endMinute.coerceIn(0, 59)),
            )
        }
        AutomationConditionKind.WEEKDAY -> {
            val required = c.weekday?.weekdays ?: return true
            required.isEmpty() || weekdayIso(now.toLocalDate()) in required
        }
        AutomationConditionKind.WIFI -> {
            val w = c.wifi ?: return true
            if (w.onConnect) {
                state.wifiConnected && w.ssid.equals(state.wifiSsid, ignoreCase = true)
            } else {
                !state.wifiConnected ||
                    state.wifiSsid.isNullOrBlank() ||
                    !w.ssid.equals(state.wifiSsid, ignoreCase = true)
            }
        }
        AutomationConditionKind.BLUETOOTH -> {
            val b = c.bluetooth ?: return true
            val connected = state.bluetoothConnectedAddresses.any { it.equals(b.deviceAddress, true) }
            if (b.onConnect) connected else !connected
        }
        AutomationConditionKind.GEOFENCE -> {
            val g = c.geofence ?: return true
            val lat = state.latitude ?: return false
            val lon = state.longitude ?: return false
            val inside = haversineMeters(g.latitude, g.longitude, lat, lon) <= g.radiusMeters
            if (g.onEnter) inside else !inside
        }
        AutomationConditionKind.AQARA_SENSOR -> {
            val s = c.sensor ?: return true
            val attrs = state.sensorAttributesByEndpoint[s.endpointId] ?: return false
            evaluateSensorCondition(s, attrs, null)
        }
        AutomationConditionKind.TIME -> true
    }

    fun constraintSatisfied(c: AutomationConstraint, now: ZonedDateTime): Boolean = when (c.kind) {
        AutomationConstraintKind.WEEKDAY -> {
            val required = c.weekday?.weekdays ?: return true
            required.isEmpty() || weekdayIso(now.toLocalDate()) in required
        }
        AutomationConstraintKind.TIME_WINDOW -> {
            val tw = c.timeWindow ?: return true
            timeWithinWindow(
                now.toLocalTime(),
                LocalTime.of(tw.startHour.coerceIn(0, 23), tw.startMinute.coerceIn(0, 59)),
                LocalTime.of(tw.endHour.coerceIn(0, 23), tw.endMinute.coerceIn(0, 59)),
            )
        }
    }

    fun timeWithinWindow(t: LocalTime, start: LocalTime, end: LocalTime): Boolean =
        if (start <= end) {
            !t.isBefore(start) && !t.isAfter(end)
        } else {
            !t.isAfter(end) || !t.isBefore(start)
        }

    fun timeTriggerMatches(
        trigger: AutomationTimeTrigger,
        now: ZonedDateTime = ZonedDateTime.now(),
        lastTriggeredDate: LocalDate? = null,
    ): Boolean {
        if (now.hour != trigger.hour || now.minute != trigger.minute) return false
        if (trigger.weekdays.isNotEmpty() && weekdayIso(now.toLocalDate()) !in trigger.weekdays) return false
        if (lastTriggeredDate == now.toLocalDate()) return false
        return true
    }

    fun canFireAfterCooldown(rule: LocalAutomationRule, nowMs: Long = System.currentTimeMillis()): Boolean {
        val last = rule.lastTriggeredAtMs ?: return true
        val elapsedSec = (nowMs - last) / 1000
        return elapsedSec >= rule.cooldownSeconds
    }

    fun sensorValueChangedEnough(
        rule: LocalAutomationRule,
        newSnapshot: String,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val prev = rule.lastSensorSnapshot
        if (prev == newSnapshot) return false
        val last = rule.lastTriggeredAtMs
        if (last != null && nowMs - last < rule.debounceMs) return false
        return true
    }

    fun evaluateSensorCondition(
        trigger: AutomationSensorTrigger,
        attributes: Map<String, String>,
        previousAttributes: Map<String, String>? = null,
    ): Boolean {
        val key = when (trigger.field) {
            SensorField.TEMPERATURE -> "temperature"
            SensorField.HUMIDITY -> "humidity"
            SensorField.ILLUMINANCE -> listOf("illuminance", "lux", "brightness").firstOrNull { attributes.containsKey(it) }
            SensorField.CONTACT -> listOf("contact", "door", "on_off").firstOrNull { attributes.containsKey(it) }
            SensorField.MOTION -> listOf("motion", "occupancy", "presence").firstOrNull { attributes.containsKey(it) }
            SensorField.POWER -> "on_off"
        } ?: return false
        val raw = attributes[key] ?: return false
        val normalized = normalizeSensorValue(raw)
        val threshold = normalizeSensorValue(trigger.threshold)
        return when (trigger.operator) {
            SensorCompareOp.EQ -> normalized.equals(threshold, ignoreCase = true)
            SensorCompareOp.CHANGED_TO -> {
                val prevKey = key
                val prevRaw = previousAttributes?.get(prevKey)
                val prevNorm = prevRaw?.let { normalizeSensorValue(it) }
                normalized.equals(threshold, ignoreCase = true) &&
                    (prevNorm == null || !prevNorm.equals(threshold, ignoreCase = true))
            }
            SensorCompareOp.GT, SensorCompareOp.GTE, SensorCompareOp.LT, SensorCompareOp.LTE -> {
                val num = normalized.filter { it.isDigit() || it == '.' || it == '-' }.toDoubleOrNull()
                val thr = threshold.filter { it.isDigit() || it == '.' || it == '-' }.toDoubleOrNull()
                if (num == null || thr == null) {
                    normalized.equals(threshold, ignoreCase = true)
                } else {
                    when (trigger.operator) {
                        SensorCompareOp.GT -> num > thr
                        SensorCompareOp.GTE -> num >= thr
                        SensorCompareOp.LT -> num < thr
                        SensorCompareOp.LTE -> num <= thr
                        else -> false
                    }
                }
            }
        }
    }

    fun sensorSnapshot(attributes: Map<String, String>): String =
        attributes.entries.sortedBy { it.key }.joinToString("|") { "${it.key}=${it.value}" }

    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return r * c
    }

    fun geofenceTriggered(
        trigger: AutomationGeofenceTrigger,
        currentLat: Double,
        currentLon: Double,
        wasInside: Boolean?,
    ): Boolean {
        val dist = haversineMeters(trigger.latitude, trigger.longitude, currentLat, currentLon)
        val inside = dist <= trigger.radiusMeters
        return when {
            trigger.onEnter -> wasInside == false && inside
            else -> wasInside == true && !inside
        }
    }

    private fun normalizeSensorValue(raw: String): String = raw.trim()
        .removeSuffix("°C").removeSuffix("℃").removeSuffix("%").removeSuffix("lux").trim()
        .lowercase()
}