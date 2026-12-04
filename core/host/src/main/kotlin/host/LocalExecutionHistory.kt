package host

import java.time.Instant

enum class LocalExecutionStatus { VERIFIED, NOT_SENT, UNVERIFIED }

/** An acknowledged command is not verified until independent state readback succeeds. */
enum class LocalExecutionAttempt(val status: LocalExecutionStatus) {
    PRE_DISPATCH(LocalExecutionStatus.NOT_SENT),
    PROVIDER_CONFIRMED_NOT_SENT(LocalExecutionStatus.NOT_SENT),
    DELIVERY_UNKNOWN(LocalExecutionStatus.UNVERIFIED),
    READBACK_VERIFIED(LocalExecutionStatus.VERIFIED),
}

/** Session-only record. Intentionally cannot hold a target, argument, result body, or credential. */
data class LocalExecutionEntry internal constructor(
    val completedAt: Instant,
    val status: LocalExecutionStatus,
)

class LocalExecutionHistory private constructor(private val snapshot: List<LocalExecutionEntry>) {
    constructor() : this(emptyList())

    val entries: List<LocalExecutionEntry> get() = snapshot.toList()

    fun recordManualDeviceControl(
        attempt: LocalExecutionAttempt,
        completedAt: Instant = Instant.now(),
    ): LocalExecutionHistory = LocalExecutionHistory(
        (listOf(LocalExecutionEntry(completedAt, attempt.status)) + snapshot).take(MAX_ENTRIES),
    )

    private companion object { const val MAX_ENTRIES = 30 }
}
