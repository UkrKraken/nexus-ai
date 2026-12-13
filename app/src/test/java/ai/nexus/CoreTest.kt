package ai.nexus

import java.io.*
import java.time.LocalDate
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class CoreTest {
    @Test fun precedence() {
        assertEquals(512.0,Calculator("2^3^2").value(),.001)
        assertEquals(-4.0,Calculator("-2^2").value(),.001)
        assertEquals(7.5,Calculator("(2+3)*1,5").value(),.001)
        assertEquals(.5,Calculator("sin(deg(30))").value(),.0001)
    }
    @Test fun rejectCodeAndNonFiniteValues() {
        listOf("1/0","sqrt(-1)","exit(0)","0;1","4+","1 km to kg","(".repeat(500)).forEach {
            assertTrue(runCatching { Calculator.calculate(it) }.isFailure)
        }
    }
    @Test fun conversion() = assertEquals("2500.0",Calculator.calculate("2.5 km to m").substringBefore(' '))
    @Test fun routesOnlyExplicitCalls() {
        assertEquals(Call("calculator","2+2"),Tools.parse("=2+2"))
        assertEquals(Call("location"), Tools.parse("Де я?"))
        assertNull(Tools.parse("не надо =1+1"))
        assertTrue(runCatching { Tools.validate(Call("shell","ls")) }.isFailure)
        assertTrue(runCatching { Tools.validate(Call("location","x")) }.isFailure)
        assertTrue(runCatching { Tools.validate(Call("reminder","x".repeat(257))) }.isFailure)
    }
    @Test fun contextLimits() {
        assertEquals(1024,contextSize(4096,900))
        assertEquals(2048,contextSize(2048,2400))
    }
    @Test fun voiceActivity() {
        val vad = Vad()
        repeat(100) { assertFalse(vad.accept(0.0)) }
        assertFalse(vad.detected)
        repeat(10) { assertFalse(vad.accept(.08)) }
        assertTrue(vad.detected)
        repeat(34) { assertFalse(vad.accept(0.0)) }
        assertTrue(vad.accept(0.0))
    }
    @Test fun hiddenReasoning() {
        assertEquals("",visible("<think>private"))
        assertEquals("ответ",visible("<think>x</think>\nответ"))
        assertFalse(escaped("<|im_end|>").contains("<|"))
    }
    @Test fun retrieval() {
        val hits = listOf(Hit("a",1,"Кубики"),Hit("b",2,"Синие кубики"))
        assertEquals("b",rank(hits,terms("Синие кубики?")).first().name)
        assertEquals(listOf("кубики"),terms("Что «кубики» кубики?"))
    }
    @Test fun boundedImport() {
        assertTrue(runCatching { checkSpace(100,99,100*MB) }.isFailure)
        assertTrue(runCatching { checkSpace(1,100,MB) }.isFailure)
        assertTrue(runCatching { runBlocking { ByteArray(500).inputStream().copyBounded(ByteArrayOutputStream(),100) } }.isFailure)
    }
    @Test fun cancelImport() = runBlocking {
        val out = ByteArrayOutputStream()
        val job = launch {
            ByteArray(200000).inputStream().copyBounded(out,300000) { cancel() }
        }
        job.join()
        assertTrue(job.isCancelled)
        assertEquals(65536,out.size())
    }
    @Test fun graphDetour() = runBlocking {
        val p = listOf(Point(0.0,0.0),Point(.001,0.0),Point(.001,.001),Point(0.0,.001),Point(.002,.002))
        val m = Region(LocalDate.now(),p,listOf(intArrayOf(0,1,2,3)),listOf(Place("Test",p[0])))
        val route = m.route(p[0],p[3])
        assertEquals(4,route.points.size)
        assertEquals(333.6,route.meters,1.0)
        assertTrue(runCatching { m.route(p[0],p[4]) }.isFailure)
        assertTrue(runCatching { m.route(Point(1.0,1.0),p[3]) }.isFailure)
        assertEquals("Test",m.reverse(p[0])?.label)
        assertEquals(1,m.search("tes").size)
    }
    @Test fun malformedMap() {
        val f = File.createTempFile("bad",".nexusmap")
        try {
            f.writeText("NEXUS1\t2026-01-01\nN\t0\t0\nW\t0\t1")
            assertTrue(runCatching { runBlocking { Region.load(f) } }.isFailure)
        } finally { f.delete() }
    }
}
