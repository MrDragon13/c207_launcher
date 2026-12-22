package com.c207.drive.vehicle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CanFrameCoalescerTest {
    private val tasks = mutableListOf<() -> Unit>()
    private val delays = mutableListOf<Long>()
    private val deliveries = mutableListOf<Map<Int, RawCanC207Decoder.Reading>>()
    private val observations = mutableListOf<Pair<Map<Int, RawCanC207Decoder.Reading>, Long?>>()
    private var deliverResult = true

    private fun coalescer() = CanFrameCoalescer(
        deliver = { batch ->
            deliveries += batch
            deliverResult
        },
        observe = { batch, timestampMs -> observations += batch to timestampMs },
        schedule = { delayMs, task ->
            delays += delayMs
            tasks += task
        }
    )

    private fun engine(rpm: Int) = RawCanC207Decoder.Reading.Engine(
        rpm = rpm,
        coolantTempC = null,
        combinedGasRaw = 0,
        gasPedalRaw = 0,
        loadRaw = 0
    )

    private fun controls(left: Boolean = false, right: Boolean = false) =
        RawCanC207Decoder.Reading.DriverControls(
            leftBlinker = left,
            rightBlinker = right,
            highBeamToggle = false,
            highBeamMomentary = false,
            wheelButtonB4 = 0,
            wheelButtonB5 = 0
        )

    private fun fuel(liters: Int = 33) = RawCanC207Decoder.Reading.Fuel(
        percent = 50,
        rawByte0 = liters,
        liters = liters
    )

    @Test
    fun `coalesces normal frames within the 100 ms window and delivers only changed values`() {
        val coalescer = coalescer()
        coalescer.enqueue(0x105, engine(800))
        coalescer.enqueue(0x105, engine(900))
        assertTrue(deliveries.isEmpty())
        assertEquals(listOf(100L), delays)
        assertEquals(1, tasks.size)

        tasks.single().invoke()

        assertEquals(listOf(mapOf(0x105 to engine(900))), deliveries)
        assertEquals(listOf(mapOf(0x105 to engine(900)) to null), observations)
    }

    @Test
    fun `identical repeated value is observed on flush but not re-delivered`() {
        val coalescer = coalescer()
        coalescer.enqueue(0x10c, fuel(33))
        tasks.removeAt(0).invoke()
        coalescer.enqueue(0x10c, fuel(33))
        tasks.removeAt(0).invoke()

        assertEquals(2, observations.size)
        assertEquals(1, deliveries.size)
        assertEquals(mapOf(0x10c to fuel(33)), deliveries.single())
    }

    @Test
    fun `urgent blinker edge delivers immediately and still reaches observations on flush`() {
        val coalescer = coalescer()
        coalescer.enqueue(0x045, controls(left = true))

        assertEquals(listOf(mapOf(0x045 to controls(left = true))), deliveries)

        tasks.single().invoke()

        assertEquals(listOf(mapOf(0x045 to controls(left = true)) to null), observations)
        assertEquals(1, deliveries.size)
    }

    @Test
    fun `rejected urgent delivery is retried by the next identical frame`() {
        val coalescer = coalescer()
        deliverResult = false
        coalescer.enqueue(0x045, controls(left = true))
        assertEquals(1, deliveries.size)

        deliverResult = true
        coalescer.enqueue(0x045, controls(left = true))
        assertEquals(2, deliveries.size)

        tasks.single().invoke()
        assertEquals(2, deliveries.size)
    }

    @Test
    fun `rejected batch is not marked delivered and retries on next flush`() {
        val coalescer = coalescer()
        deliverResult = false
        coalescer.enqueue(0x105, engine(800))
        tasks.removeAt(0).invoke()
        assertEquals(1, deliveries.size)

        deliverResult = true
        coalescer.enqueue(0x105, engine(800))
        tasks.removeAt(0).invoke()
        assertEquals(2, deliveries.size)
        assertEquals(mapOf(0x105 to engine(800)), deliveries.last())

        coalescer.enqueue(0x105, engine(800))
        tasks.removeAt(0).invoke()
        assertEquals(2, deliveries.size)
    }

    @Test
    fun `blinker off-on-off sequence delivers every edge`() {
        val coalescer = coalescer()
        val frames = listOf(controls(left = false), controls(left = true), controls(left = false))
        frames.forEach { coalescer.enqueue(0x045, it) }

        assertEquals(frames.map { mapOf(0x045 to it) }, deliveries)
    }

    @Test
    fun `vin fragments with the same id bypass per-id coalescing`() {
        val coalescer = coalescer()
        val first = RawCanC207Decoder.Reading.VinFragment(0, "WDB1234")
        val second = RawCanC207Decoder.Reading.VinFragment(1, "5678901")
        coalescer.enqueue(0x204, first)
        coalescer.enqueue(0x204, second)

        assertEquals(listOf(mapOf(0x204 to first), mapOf(0x204 to second)), deliveries)
    }

    @Test
    fun `reset drops pending state and ignores stale scheduled flush`() {
        val coalescer = coalescer()
        coalescer.enqueue(0x105, engine(800))
        coalescer.reset()
        val stale = tasks.single()

        coalescer.enqueue(0x105, engine(900))
        stale.invoke()
        assertTrue(deliveries.isEmpty())
        assertTrue(observations.isEmpty())

        tasks.last().invoke()
        assertEquals(listOf(mapOf(0x105 to engine(900)) to null), observations)
        assertEquals(listOf(mapOf(0x105 to engine(900))), deliveries)
    }

    @Test
    fun `wheel timestamp is observed with the batch`() {
        val coalescer = coalescer()
        val wheels = RawCanC207Decoder.Reading.WheelSpeeds(10f, 11f, 12f, 13f)
        coalescer.enqueue(0x203, wheels, timestampMs = 4242L)
        tasks.removeAt(0).invoke()
        assertEquals(listOf(mapOf(0x203 to wheels) to 4242L), observations)

        coalescer.enqueue(0x105, engine(800))
        tasks.removeAt(0).invoke()
        assertNull(observations.last().second)
    }
}
