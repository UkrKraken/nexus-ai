package ai.nexus

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import org.maplibre.android.MapLibre
import org.maplibre.android.maps.*
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import kotlinx.coroutines.*

private fun Point.json() = "[$lon,$lat]"
private fun style(region: Region, path: Route?, pins: List<Point>): String {
    val roads = region.ways.joinToString(",") { ids -> ids.joinToString(",", "[","]") { region.nodes[it].json() } }
    val route = path?.points?.joinToString(",","[","]") { it.json() }.orEmpty()
    val markers = pins.joinToString(",") { it.json() }
    return """
        {"version":8,"sources":{
        "roads":{"type":"geojson","data":{"type":"MultiLineString","coordinates":[$roads]}},
        "pins":{"type":"geojson","data":{"type":"MultiPoint","coordinates":[$markers]}},
        "walk":{"type":"geojson","data":{"type":"MultiLineString","coordinates":[$route]}}},
        "layers":[{"id":"bg","type":"background","paint":{"background-color":"#17182d"}},
        {"id":"network","type":"line","source":"roads","paint":{"line-color":"#707398","line-width":2}},
        {"id":"route","type":"line","source":"walk","paint":{"line-color":"#86f3df","line-width":5}},
        {"id":"dot","type":"circle","source":"pins","paint":{"circle-color":"#b9afff","circle-radius":7}}]}
    """.trimIndent()
}

@Composable private fun MapPanel(vm: Assistant, region: Region) = with(vm) {
    val pins = listOfNotNull(start?.point ?: gps?.point(),end?.point)
    val json by produceState("",region,path,pins) { value = withContext(Dispatchers.Default) { style(region,path,pins) } }
    val view = remember {
        runCatching {
            MapLibre.getInstance(app)
            MapView(app).also { it.onCreate(null) }
        }.getOrNull()
    }
    if (view==null) { Text("MapLibre недоступен"); return@with }
    LifecycleResumeEffect(view) {
        view.onStart()
        view.onResume()
        onPauseOrDispose { view.onPause(); view.onStop() }
    }
    DisposableEffect(view) { onDispose { view.onDestroy() } }
    AndroidView({ view },Modifier.fillMaxWidth().height(320.dp))
    LaunchedEffect(json) {
        if (json.isNotBlank()) view.getMapAsync { map ->
            val at = pins.lastOrNull() ?: region.nodes[region.nodes.size/2]
            map.cameraPosition = CameraPosition.Builder().target(LatLng(at.lat,at.lon)).zoom(15.0).build()
            map.setStyle(Style.Builder().fromJson(json))
        }
    }
}
@Composable fun Maps(vm: Assistant) = with(vm) {
    var q by remember { mutableStateOf("") }
    var age by remember { mutableLongStateOf(0L) }
    LaunchedEffect(gps) { while (true) { age = gps?.age() ?: break; delay(1000) } }
    val request = rememberLauncherForActivityResult(RequestMultiplePermissions()) {
        launchTask { need("gps"); gps = fix(app); path = null }
    }
    Panel {
        Text("GPS · " + if (app.granted(Manifest.permission.ACCESS_FINE_LOCATION)) "✓" else "нет доступа")
        gps?.let { Text("± " + it.accuracy + " м · $age с\n" + it.latitude + ", " + it.longitude) }
        Actions {
            Btn(tr("Где я?","Де я?","Where am I?"),!busy && enabled("gps")) {
                request.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION))
            }
            Btn(tr("Рядом","Поруч","Nearby"),gps!=null) { launchTask { need("address"); places = listOfNotNull(map().reverse(gps!!.point())); if (places.isEmpty()) status="Нет точек в радиусе 300 м" } }
            Btn(tr("Открыть карту","Відкрити мапу","Open map"),!busy) { launchTask { map() } }
            DocumentButton(tr("Импорт","Імпорт","Import"),vm,"map")
        }
    }
    region?.takeIf { enabled("map") }?.let { m ->
        MapPanel(vm,m)
        Hint("© OpenStreetMap contributors · ODbL · " + m.date + "\nТолько граф проходов. Не учитывает текущие опасности и перекрытия. Проверяйте путь на месте.")
    }
    Panel {
        Field(q,tr("Улица, адрес или POI","Вулиця, адреса або POI","Street, address or POI")) { q = it }
        Btn(tr("Поиск","Пошук","Search")) { launchTask {
            need("address")
            places = map().search(q)
            if (places.isEmpty()) status = "Не найдено"
        } }
        Text("A · " + (start?.label ?: "GPS") + "\nB · " + (end?.label ?: "—"))
        Actions {
            Btn("A = GPS") { start = null; path = null }
            Btn(tr("Пешком","Пішки","Walk"),!busy) { launchTask { route() } }
        }
        path?.let { Heading(it.description()); Hint("Между узлами графа, привязка до 100 м") }
    }
    val saved by remember { dao.favorites() }.collectAsState(emptyList())
    (places + saved.map { Place(it.label, Point(it.lat,it.lon)) }).distinct().forEach { p ->
        Panel {
            Text(p.label)
            Hint(p.point.lat.toString() + ", " + p.point.lon)
            Actions {
                Btn("A") { start = p; path = null }
                Btn("B") { end = p; path = null }
                val f = Favorite(p.label,p.point.lat,p.point.lon)
                Btn(if (f in saved) tr("★ Убрать","★ Прибрати","★ Remove") else tr("☆ Сохранить","☆ Зберегти","☆ Save")) {
                    launchTask { if (f in saved) dao.drop(f) else dao.save(f) }
                }
            }
        }
    }
}
