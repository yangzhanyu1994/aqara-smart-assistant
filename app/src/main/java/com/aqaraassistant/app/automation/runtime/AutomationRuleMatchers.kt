package com.aqaraassistant.app.automation.runtime

import com.aqaraassistant.app.automation.AutomationConditionKind
import com.aqaraassistant.app.automation.AutomationRuleCompat
import com.aqaraassistant.app.automation.LocalAutomationRule

internal object AutomationRuleMatchers {

    fun rulesWithConditionKind(
        rules: List<LocalAutomationRule>,
        kind: AutomationConditionKind,
    ): Sequence<Pair<LocalAutomationRule, Int>> = sequence {
        rules.filter { it.enabled }.forEach { rule ->
            AutomationRuleCompat.resolvedConditions(rule).forEachIndexed { index, c ->
                if (c.kind == kind) yield(rule to index)
            }
        }
    }
}