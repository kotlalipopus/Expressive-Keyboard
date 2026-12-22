package com.expressive.keyboard

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Только главный поток IME. Следующий жест использует уже вставленное предыдущее слово. */
internal class GlideQueue(private val scope: CoroutineScope) {
    private val waiting = ArrayDeque<suspend () -> Unit>()
    private var worker: Job? = null
    val pending: Boolean get() = worker?.isActive == true

    fun enqueue(decode: suspend () -> Unit) {
        waiting.addLast(decode)
        if (pending) return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                while (isActive && waiting.isNotEmpty()) {
                    waiting.removeFirst().invoke()
                }
            } finally {
                // Отменённый расчёт может завершиться уже в следующем поле.
                if (worker === coroutineContext[Job]) waiting.clear()
            }
        }
        worker = job
        job.start()
    }

    fun cancel() {
        waiting.clear()
        worker?.cancel()
    }
}
