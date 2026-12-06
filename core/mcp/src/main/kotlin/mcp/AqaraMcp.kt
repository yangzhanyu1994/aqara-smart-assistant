package mcp

import host.ToolId
import java.net.URI

/** Official Aqara remote MCP defaults. Registration does not connect or operate devices. */
object AqaraMcp {
    const val serverId = "aqara"
    private val endpoint = URI.create("https://agent.aqara.com/open/mcp")
    /** Documented official tools (fixtures/tests); live chat discovers the server catalog at runtime. */
    val documentedOfficialToolNames: List<String> = listOf(
        "all_homes_inquiry",
        "switch_home",
        "position_base_inquiry",
        "device_base_inquiry",
        "device_status_inquiry",
        "device_status_control",
        "fuzzy_device_batch_control",
        "device_log_inquiry",
        "device_firmware_inquiry",
        "device_firmware_upgrade",
        "scene_base_inquiry",
        "scene_run",
        "scene_execution_history_inquiry",
        "shortcut_base_inquiry",
        "automation_base_inquiry",
        "automation_enable_disable",
        "automation_execution_history_inquiry",
    )

    private val documentedReadTools = setOf(
        "all_homes_inquiry",
        "position_base_inquiry",
        "device_base_inquiry",
        "device_status_inquiry",
        "device_log_inquiry",
        "device_firmware_inquiry",
        "scene_base_inquiry",
        "scene_execution_history_inquiry",
        "automation_base_inquiry",
        "automation_execution_history_inquiry",
        "shortcut_base_inquiry",
    )

    fun config(): McpServerConfig = McpServerConfig(serverId, endpoint)

    /** Optional read-only policy for explicit local use; grants nothing to another service. */
    fun readOnlyPolicy(): McpAuthorization = McpAuthorization { id: ToolId, _ ->
        id.serverId == serverId && id.name in documentedReadTools
    }
}
