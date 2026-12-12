package com.aqaraassistant.app

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Main-thread owner. A turn may stop waiting without cancelling the shared native load. */
internal class LocalModelOperations(private val scope: CoroutineScope) {
    private var tail: Job? = null

    fun enqueue(action: suspend () -> Unit): Job {
        val previous = tail
        val task = scope.launch(start = CoroutineStart.LAZY) {
            previous?.join()
            action()
        }
        tail = task
        task.start()
        return task
    }

    fun restore(saved: () -> String?, load: suspend (String) -> Unit): Job? {
        tail?.takeIf { it.isActive }?.let { return it }
        val id = saved() ?: return null
        return enqueue { load(id) }
    }
}
