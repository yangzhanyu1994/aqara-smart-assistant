package mcp

import host.ToolId
import java.net.URI

/** Official Aqara remote MCP defaults. Registration does not connect or operate devices. */
object AqaraMcp {
    const val serverId = "aqara"
    private val endpoint = URI.create("https://agent.aqara.com/open/mcp")
    private val documentedReadTools = setOf(
        "all_homes_inquiry",
        "position_base_inquiry",
        "device_base_inquiry",
        "device_status_inquiry",
        "scene_base_inquiry",
        "automation_base_inquiry",
    )

    fun config(): McpServerConfig = McpServerConfig(serverId, endpoint)

    /** Optional read-only policy for explicit local use; grants nothing to another service. */
    fun readOnlyPolicy(): McpAuthorization = McpAuthorization { id: ToolId, _ ->
        id.serverId == serverId && id.name in documentedReadTools
    }
}
