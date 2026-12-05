package app.vlessa

import org.junit.Assert.assertEquals
import org.junit.Test

class TrafficTest {
    @Test fun aDayAddsUp() {
        val log = TrafficLog.parse(null)
        log.add(100, 10, 200)
        log.add(100, 5, 50)
        assertEquals(listOf(TrafficLog.Day(100, 15, 250)), log.last(1, 100))
    }

    @Test fun daysWithoutARecordAreZeros() {
        val log = TrafficLog.parse(null)
        log.add(98, 1, 2)
        log.add(100, 3, 4)
        assertEquals(
            listOf(TrafficLog.Day(98, 1, 2), TrafficLog.Day(99, 0, 0), TrafficLog.Day(100, 3, 4)),
            log.last(3, 100),
        )
    }

    @Test fun onlyTheLastThirtyDaysAreKept() {
        val log = TrafficLog.parse(null)
        log.add(70, 1, 1)
        log.add(71, 2, 2)
        log.add(100, 3, 3)
        assertEquals(listOf(TrafficLog.Day(70, 0, 0), TrafficLog.Day(71, 2, 2)), TrafficLog.parse(log.json()).last(2, 71))
    }

    @Test fun itSurvivesBeingWrittenAndRead() {
        val log = TrafficLog.parse(null)
        log.add(100, 7, 9)
        assertEquals(listOf(TrafficLog.Day(100, 7, 9)), TrafficLog.parse(log.json()).last(1, 100))
    }

    @Test fun aBrokenRecordStartsOver() {
        assertEquals("{}", TrafficLog.parse("not json").json())
        assertEquals("{}", TrafficLog.parse("""{"100":[1,2],"x":[1]}""").json())
    }

    @Test fun theMeterCountsWhatCameSinceTheLastLook() {
        val m = TrafficMeter()
        assertEquals(100L to 1000L, m.since(100, 1000))
        assertEquals(20L to 500L, m.since(120, 1500))
        assertEquals(0L to 0L, m.since(120, 1500))
    }

    @Test fun aCoreThatStartedOverCountsFromZero() {
        val m = TrafficMeter()
        m.since(100, 1000)
        assertEquals(30L to 40L, m.since(30, 40))
        assertEquals(5L to 5L, m.since(35, 45))
    }
}
