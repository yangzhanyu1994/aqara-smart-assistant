package com.aqaraassistant.app.automation

import java.time.ZonedDateTime

object AutomationRuleLogic {

    fun shouldFireAfterEvent(
        rule: LocalAutomationRule,
        firedConditionIndex: Int,
        now: ZonedDateTime = ZonedDateTime.now(),
        state: AutomationStateContext = AutomationStateContext(null, false),
    ): Boolean {
        if (!AutomationEvaluator.canFireAfterCooldown(rule)) return false
        val conditions = AutomationRuleCompat.resolvedConditions(rule)
        if (conditions.isEmpty()) return AutomationEvaluator.constraintsMet(rule, now)
        return when (rule.constraintLogic) {
            AutomationConstraintLogic.OR -> true
            AutomationConstraintLogic.AND -> {
                conditions.forEachIndexed { index, c ->
                    if (index == firedConditionIndex) return@forEachIndexed
                    if (!AutomationEvaluator.conditionStateMet(c, now, state)) return false
                }
                true
            }
        }
    }

    fun shouldFireOnTimeTick(
        rule: LocalAutomationRule,
        now: ZonedDateTime = ZonedDateTime.now(),
        state: AutomationStateContext = AutomationStateContext(null, false),
    ): Boolean {
        if (!AutomationEvaluator.canFireAfterCooldown(rule)) return false
        val conditions = AutomationRuleCompat.resolvedConditions(rule)
        val timeMatches = conditions.mapIndexedNotNull { index, c ->
            if (c.kind != AutomationConditionKind.TIME) null
            else index to (c.time?.let { AutomationEvaluator.timeTriggerMatches(it, now) } == true)
        }
        if (timeMatches.none { it.second }) return false
        return when (rule.constraintLogic) {
            AutomationConstraintLogic.OR -> true
            AutomationConstraintLogic.AND -> {
                conditions.forEach { c ->
                    if (c.kind == AutomationConditionKind.TIME) return@forEach
                    if (!AutomationEvaluator.conditionStateMet(c, now, state)) return false
                }
                true
            }
        }
    }

    fun geofenceConditionKey(ruleId: String, index: Int): String = "$ruleId#$index"
}