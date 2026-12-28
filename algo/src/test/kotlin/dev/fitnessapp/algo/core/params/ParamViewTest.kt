package dev.fitnessapp.algo.core.params

import dev.fitnessapp.algo.testing.TestParams
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import org.junit.jupiter.api.Test
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CyclicBarrier

class ParamViewTest {
    private val base = TestParams.defaults()
    private val numberKeys = base.values().filterValues { it is JsonPrimitive && !it.isString && it.booleanOrNull == null }.keys.sorted()

    @Test
    fun `a value read twice is one read key, and a fork starts without any`() {
        val v = base.fork()
        val key = numberKeys.first()
        v.double(key) shouldBe v.double(key)
        v.readKeys() shouldBe listOf(key)
        v.fork().readKeys() shouldBe emptyList()
    }

    /** The app hands one view to the week planner and the challenge planner at the same time. */
    @Test
    fun `one view can be read from several threads at once`() {
        val failures = ConcurrentLinkedQueue<Throwable>()
        repeat(150) { round ->
            val v = base.fork()
            val go = CyclicBarrier(6)
            val threads = List(6) { t ->
                Thread {
                    val keys = numberKeys.drop((t * 37 + round) % numberKeys.size) + numberKeys.take((t * 37 + round) % numberKeys.size)
                    go.await()
                    runCatching { keys.forEach { v.double(it) } }.onFailure { failures += it }
                }.apply { isDaemon = true; start() }
            }
            threads.forEach { it.join(10_000) }
            threads.count { it.isAlive } shouldBe 0
            if (failures.isEmpty()) v.readKeys() shouldBe numberKeys
        }
        failures.map { it.toString() }.distinct().shouldBeEmpty()
    }
}
