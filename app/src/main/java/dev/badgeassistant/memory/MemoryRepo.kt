package dev.badgeassistant.memory

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Where [Memory] lives. [update] applies a change atomically and publishes the result. */
interface MemoryRepo {
    val memory: StateFlow<Memory>
    fun update(change: (Memory) -> Memory)
}

/** [MemoryRepo] kept only in memory: for tests, and as a fallback if the encrypted store can't open. */
class InMemoryRepo(initial: Memory = Memory()) : MemoryRepo {
    private val _memory = MutableStateFlow(initial)
    override val memory: StateFlow<Memory> = _memory

    override fun update(change: (Memory) -> Memory) {
        synchronized(this) { _memory.value = change(_memory.value) }
    }
}
