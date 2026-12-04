package host
import kotlin.test.*
class ToolIdTest {
    @Test fun distinctServers() { assertNotEquals(ToolId("a","control"), ToolId("b","control")) }
    @Test fun rejectsBlank() { assertFailsWith<IllegalArgumentException> { ToolId("", "control") } }
}
