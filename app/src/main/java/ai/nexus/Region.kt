package ai.nexus

import java.io.File
import java.time.LocalDate
import java.util.PriorityQueue
import kotlin.math.*
import kotlinx.coroutines.*

data class Point(val lat: Double, val lon: Double) {
    init { require(lat in -90.0..90.0 && lon in -180.0..180.0) }
    fun distance(p: Point): Double {
        val a = sin(Math.toRadians(lat - p.lat) / 2).pow(2) + cos(Math.toRadians(lat)) *
            cos(Math.toRadians(p.lat)) * sin(Math.toRadians(lon - p.lon) / 2).pow(2)
        return 12742000 * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }
}
data class Place(val label: String, val point: Point)
data class Route(val points: List<Point>, val meters: Double) {
    fun description() = "≈ " + meters.roundToInt() + " м · " + ceil(meters / 75).toInt() + " мин (4,5 км/ч) · OSM"
}
interface NavigationEngine {
    fun search(q: String): List<Place>
    fun reverse(p: Point): Place?
    suspend fun route(from: Point, to: Point): Route
}

class Region(val date: LocalDate, val nodes: List<Point>, val ways: List<IntArray>, val places: List<Place>) : NavigationEngine {
    private val links = Array(nodes.size) { mutableListOf<Int>() }
    init {
        require(ways.isNotEmpty() && nodes.isNotEmpty())
        ways.forEach { way ->
            require(way.size >= 2)
            for (i in 1..way.lastIndex) {
                val a = way[i-1]
                val b = way[i]
                require(a in nodes.indices && b in nodes.indices)
                links[a].add(b)
                links[b].add(a)
            }
        }
    }
    override fun search(q: String) = places.asSequence().filter { q.isNotBlank() && it.label.contains(q, true) }.take(20).toList()
    override fun reverse(p: Point) = places.minByOrNull { it.point.distance(p) }?.takeIf { it.point.distance(p) < 300 }
    private fun snap(p: Point): Int = nodes.indices.minBy { nodes[it].distance(p) }.also {
        require(nodes[it].distance(p) <= 100) { "Нет узла графа в пределах 100 м" }
    }
    override suspend fun route(from: Point, to: Point): Route {
        val start = snap(from)
        val end = snap(to)
        require(start != end) { "Один и тот же узел" }
        val prev = IntArray(nodes.size) { -1 }
        val cost = DoubleArray(nodes.size) { Double.POSITIVE_INFINITY }
        val queue = PriorityQueue<Pair<Int,Double>>(compareBy { it.second })
        cost[start] = 0.0
        queue.add(start to 0.0)
        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val (at, total) = queue.remove()
            if (total > cost[at]) continue
            if (at == end) break
            for (next in links[at]) {
                val d = total + nodes[at].distance(nodes[next])
                if (d < cost[next]) {
                    prev[next] = at
                    cost[next] = d
                    queue.add(next to d)
                }
            }
        }
        check(prev[end] != -1) { "Нет доступного маршрута" }
        return Route(generateSequence(end) { prev[it].takeIf { id -> id >= 0 } }.map { nodes[it] }.toList().reversed(), cost[end])
    }
    companion object {
        suspend fun load(file: File): Region = file.bufferedReader().use { reader ->
            val head = reader.readLine().split('\t')
            require(head.first() == "NEXUS1")
            val nodes = mutableListOf<Point>()
            val ways = mutableListOf<IntArray>()
            val places = mutableListOf<Place>()
            var count = 0
            while (true) {
                currentCoroutineContext().ensureActive()
                val row = reader.readLine() ?: break
                require(row.length <= 32768)
                val a = row.split('\t')
                fun point() = Point(a[1].toDouble(), a[2].toDouble())
                when (a[0]) {
                    "N" -> nodes += point()
                    "W" -> { count += a.size; ways += IntArray(a.size - 1) { a[it+1].toInt() } }
                    "P" -> { require(a[3].length <= 160); places += Place(a[3], point()) }
                    else -> error("Формат карты")
                }
                require(count <= 350000 && nodes.size <= 180000 && places.size <= 100000)
            }
            Region(LocalDate.parse(head[1]), nodes, ways, places)
        }
    }
}
