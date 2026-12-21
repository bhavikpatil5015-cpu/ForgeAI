package com.forge.ai.domain.agent

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.produceIn

// Keep the first token immediate. Drain bounded bursts without conflating text or
// letting an upstream transport failure overtake already received content.
internal fun Flow<String>.batchText(): Flow<String> = flow {
    coroutineScope {
        val chunks = this@batchText.map { Result.success(it) }
            .catch { emit(Result.failure(it)) }.buffer(256).produceIn(this)
        val first = chunks.receiveCatching().getOrNull() ?: return@coroutineScope
        emit(first.getOrThrow())
        val buffer = StringBuilder()
        while (true) {
            buffer.append(chunks.receiveCatching().getOrNull()?.getOrThrow() ?: break)
            delay(32)
            while (buffer.length < 8192) {
                val next = chunks.tryReceive().getOrNull() ?: break
                if (next.isFailure) {
                    emit(buffer.toString())
                    throw next.exceptionOrNull()!!
                }
                buffer.append(next.getOrThrow())
            }
            emit(buffer.toString())
            buffer.clear()
        }
    }
}
