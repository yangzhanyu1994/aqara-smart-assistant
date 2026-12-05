package com.aqaraassistant.app.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationEditorDraftTest {

    @Test
    fun savesWithoutStateConditions() {
        val draft = AutomationEditorDraft(
            name = "纯触发",
            triggers = mutableListOf(
                ManualAutomationForm.ConditionLine(
                    type = ManualAutomationForm.ConditionType.TIME,
                    timeText = "07:30",
                ),
            ),
            actions = mutableListOf(
                ManualAutomationForm.ActionLine(
                    type = ManualAutomationForm.ActionType.SPEAK,
                    speakText = "早安",
                ),
            ),
        )
        assertTrue(draft.canSave())
        val rule = ManualAutomationForm.build(draft.toFormInput()).getOrThrow()
        assertEquals(1, AutomationRuleCompat.resolvedConditions(rule).size)
        assertEquals(0, draft.states.size)
    }

    @Test
    fun roundTripsExecuteOnceAndEnabled() {
        val rule = LocalAutomationRule(
            name = "一次",
            enabled = true,
            executeOnce = true,
            trigger = AutomationTrigger(AutomationTriggerKind.TIME, time = AutomationTimeTrigger(8, 0)),
            conditions = listOf(
                AutomationCondition(AutomationConditionKind.TIME, time = AutomationTimeTrigger(8, 0)),
            ),
            actions = listOf(AutomationAction(AutomationActionKind.NOTIFY, notifyTitle = "t", notifyBody = "b")),
        )
        val draft = AutomationEditorDraft.fromRule(rule)
        assertTrue(draft.executeOnce)
        val built = ManualAutomationForm.build(draft.toFormInput()).getOrThrow()
            .copy(enabled = draft.enabled, executeOnce = draft.executeOnce)
        val encoded = AutomationJsonCodec.decodeRules(AutomationJsonCodec.encodeRules(listOf(built))).single()
        assertTrue(encoded.executeOnce)
    }

    @Test
    fun canSaveRequiresTriggerAndAction() {
        val empty = AutomationEditorDraft()
        assertFalse(empty.canSave())
        val partial = AutomationEditorDraft(
            triggers = mutableListOf(
                ManualAutomationForm.ConditionLine(type = ManualAutomationForm.ConditionType.TIME, timeText = "08:00"),
            ),
        )
        assertFalse(partial.canSave())
    }
}