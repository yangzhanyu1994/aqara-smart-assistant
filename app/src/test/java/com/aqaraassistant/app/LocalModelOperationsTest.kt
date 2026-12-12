package com.aqaraassistant.app

import kotlinx.coroutines.*
import kotlin.test.*

class LocalModelOperationsTest {
    @Test fun foregroundAndMessageShareLoadEvenWhenTurnCancelled() = runBlocking {
        val ops = LocalModelOperations(this)
        val nativeLoad = CompletableDeferred<Unit>()
        var loads = 0
        val first = ops.restore({ "2b" }) { loads++; nativeLoad.await() }!!
        val waiter = launch(start = CoroutineStart.UNDISPATCHED) {
            val task = ops.restore({ "2b" }) { error("duplicate load") }
            assertSame(first, task)
            task!!.join()
        }
        waiter.cancelAndJoin()
        assertTrue(first.isActive)
        nativeLoad.complete(Unit)
        first.join()
        assertEquals(1, loads)
        assertNull(ops.restore({ null }) { error("already loaded") })
    }

    @Test fun unloadWinsOverPendingRestoreAndDisablesNextResume() = runBlocking {
        val ops = LocalModelOperations(this)
        var saved: String? = "2b"
        val events = mutableListOf<String>()
        ops.restore({ saved }) { yield(); events.add(it) }
        val unload = ops.enqueue { saved = null; events.add("unload") }
        assertSame(unload, ops.restore({ saved }) { error("reload during unload") })
        unload.join()
        assertEquals(listOf("2b", "unload"), events)
        assertNull(ops.restore({ saved }) { error("reload after unload") })
    }
}
