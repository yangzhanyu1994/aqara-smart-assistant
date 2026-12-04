package host

data class ToolId(val serverId: String, val name: String) {
    init { require(serverId.isNotBlank() && name.isNotBlank()) }
}
data class ToolDescriptor(val id: ToolId, val description: String, val inputSchemaJson: String)
sealed interface ToolResult {
    data class Success(val contentJson: String): ToolResult
    data class Failure(val code: String, val message: String): ToolResult
}
interface ToolProvider {
    suspend fun discover(): List<ToolDescriptor>
    suspend fun invoke(id: ToolId, argumentsJson: String): ToolResult
}
