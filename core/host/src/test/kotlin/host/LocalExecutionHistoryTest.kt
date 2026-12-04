package host

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LocalExecutionHistoryTest {
    @Test fun onlyReadbackCanVerify() {
        val before = LocalExecutionHistory()
        assertTrue(before.entries.isEmpty())
        val outcomes = LocalExecutionAttempt.entries.fold(before) { history, stage ->
            history.recordManualDeviceControl(stage, Instant.EPOCH)
        }.entries.reversed().map { it.status }
        assertEquals(
            listOf(LocalExecutionStatus.NOT_SENT, LocalExecutionStatus.NOT_SENT,
                LocalExecutionStatus.UNVERIFIED, LocalExecutionStatus.VERIFIED),
            outcomes,
        )
        assertTrue(before.entries.isEmpty())
    }

    @Test fun keepsAtMostThirtyMostRecentlyCompletedAttempts() {
        val history = (1L..35L).fold(LocalExecutionHistory()) { prior, second ->
            prior.recordManualDeviceControl(LocalExecutionAttempt.DELIVERY_UNKNOWN, Instant.ofEpochSecond(second))
        }
        assertEquals((35L downTo 6L).toList(), history.entries.map { it.completedAt.epochSecond })
    }
}
