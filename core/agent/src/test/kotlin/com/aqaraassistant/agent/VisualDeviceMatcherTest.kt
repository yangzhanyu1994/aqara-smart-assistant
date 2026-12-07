package com.aqaraassistant.agent

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class VisualDeviceMatcherTest {
    private val catalog = listOf(
        CatalogDeviceDescriptor("dev_living_main", "客厅主灯", roomName = "客厅", category = "light"),
        CatalogDeviceDescriptor("dev_living_strip", "客厅灯带", roomName = "客厅", category = "light"),
        CatalogDeviceDescriptor("dev_bedroom_lamp", "主卧台灯", roomName = "主卧", category = "light"),
        CatalogDeviceDescriptor("dev_study_lamp", "书房台灯", roomName = "书房", category = "light"),
    )

    @Test
    fun `matches unique device when name and room identify a single catalog entry`() {
        val result = VisualDeviceMatcher.matchFromCatalog(
            hint = VisualDeviceHint(label = "台灯", roomHint = "主卧", categoryHint = "light"),
            catalog = catalog,
        )

        val unique = assertIs<VisualMatchResult.Unique>(result)
        assertEquals("dev_bedroom_lamp", unique.device.deviceId)
    }

    @Test
    fun `returns ambiguous when visual label matches multiple rooms without roomHint`() {
        val result = VisualDeviceMatcher.matchFromCatalog(
            hint = VisualDeviceHint(label = "台灯", categoryHint = "light"),
            catalog = catalog,
        )

        val ambiguous = assertIs<VisualMatchResult.Ambiguous>(result)
        assertEquals(2, ambiguous.candidates.size)
    }

    @Test
    fun `returns not found instead of guessing nonexistent device id`() {
        val result = VisualDeviceMatcher.matchFromCatalog(
            hint = VisualDeviceHint(label = "客厅吸顶风扇", roomHint = "阳台"),
            catalog = catalog,
        )

        assertIs<VisualMatchResult.NotFound>(result)
    }
}
