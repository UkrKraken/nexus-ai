package ai.nexus

import android.app.ActivityManager
import android.os.Bundle
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

class MainActivity : ComponentActivity() {
    private val assistant by viewModels<Assistant>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { NexusUi(assistant) }
    }
    override fun onStart() {
        super.onStart()
        assistant.foreground = true
    }
    override fun onStop() {
        if (!isChangingConfigurations) assistant.foreground = false
        if (!isChangingConfigurations && (assistant.page == Page.VOICE || assistant.mic ||
                assistant.phase == Phase.TRANSCRIBING || assistant.phase == Phase.SPEAKING)) assistant.stop()
        super.onStop()
    }
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level == TRIM_MEMORY_RUNNING_CRITICAL || level >= TRIM_MEMORY_BACKGROUND) {
            assistant.stop()
            assistant.clearRegion()
            assistant.picture = null
        }
    }
}
private val voiceIcon = ImageVector.Builder("Audio",24.dp,24.dp,24f,24f).apply {
    path(fill = SolidColor(Color.Black)) {
        for ((i,h) in listOf(3f,7f,10f,5f,3f).withIndex()) {
            val x = 2f + i*4.5f
            moveTo(x,12f-h)
            horizontalLineTo(x+2f)
            verticalLineTo(12f+h)
            horizontalLineTo(x)
            close()
        }
    }
}.build()

val icons = listOf(Icons.Rounded.MailOutline, voiceIcon, Icons.Rounded.List,
    Icons.Rounded.Create, Icons.Rounded.Place, Icons.Rounded.Build, Icons.Rounded.Search,
    Icons.Rounded.AddCircle, Icons.Rounded.FavoriteBorder, Icons.Rounded.Settings, Icons.Rounded.Info)

@Composable
fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp), content = content)
    }
}
@Composable fun Heading(label: String) = Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
@Composable fun Hint(label: String) = Text(label, style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
@Composable fun Btn(label: String, enabled: Boolean = true, action: () -> Unit) =
    OutlinedButton(onClick = action, enabled = enabled) { Text(label) }
@Composable fun Ic(icon: ImageVector, title: String, action: () -> Unit) =
    IconButton(onClick = action) { Icon(icon, title) }
@Composable fun Field(value: String, label: String, lines: Int = 1, change: (String) -> Unit) =
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = lines==1,
        maxLines = lines, shape = RoundedCornerShape(16.dp))
@OptIn(ExperimentalLayoutApi::class)
@Composable fun Actions(content: @Composable FlowRowScope.() -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)
@Composable fun Toggle(label: String, on: Boolean, set: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f))
        Switch(on,set)
    }
}
@Composable fun Confirm(label: String, question: String, action: () -> Unit) {
    var show by remember { mutableStateOf(false) }
    Btn(label) { show = true }
    if (show) AlertDialog(onDismissRequest = { show = false }, title = { Text(question) },
        confirmButton = { Button(onClick = { show = false; action() }) { Text(label) } },
        dismissButton = { TextButton(onClick = { show = false }) { Text("×") } })
}
@Composable fun DocumentButton(label: String, vm: Assistant, kind: String, sha: String = "") {
    val picker = rememberLauncherForActivityResult(OpenDocument()) { uri -> uri?.let { vm.import(kind,it,sha) } }
    Btn(label, !vm.busy && vm.enabled("files")) { picker.launch(arrayOf(if (kind=="image") "image/*" else "*/*")) }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun NexusUi(vm: Assistant) = with(vm) {
    val dark = when (get("theme")) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }
    val scheme = if (dark) darkColorScheme(primary = Color(0xFFB8B2FF), onPrimary = Color(0xFF231960),
        background = Color(0xFF101018), surface = Color(0xFF101018), surfaceContainer = Color(0xFF1E1E2B),
        primaryContainer = Color(0xFF363165),onPrimaryContainer = Color(0xFFE7E3FF))
    else lightColorScheme(primary = Color(0xFF5243D2),background = Color(0xFFF9F9FF),surface = Color(0xFFF9F9FF),
        surfaceContainer = Color(0xFFEEEEFA),primaryContainer = Color(0xFFE4E0FF), onPrimaryContainer = Color(0xFF201954))
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    fun jump(next: Page) {
        if (page == Page.VOICE && next != page) stop()
        page = next
        scope.launch { drawer.close() }
    }
    val writer = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri ->
        val data = export
        export = null
        if (uri != null && data != null) launchTask {
            need("files")
            requireNotNull(app.contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use { it.write(data.second) }
            status = "✓"
        }
    }
    LaunchedEffect(export) { export?.let { writer.launch(it.first) } }
    BackHandler(page != Page.CHAT) { jump(Page.CHAT) }
    MaterialTheme(colorScheme = scheme) {
        ModalNavigationDrawer(drawerState = drawer,drawerContent = {
            ModalDrawerSheet {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(painterResource(R.drawable.mark),null,Modifier.size(62.dp))
                        Text("NEXUS AI",fontWeight = FontWeight.ExtraBold,letterSpacing = 2.sp)
                    }
                    Page.entries.forEach {
                        NavigationDrawerItem(label = { Text(tr(it.ru,it.uk,it.en)) },selected = page == it,
                            icon = { Icon(icons[it.ordinal],null) },onClick = { jump(it) })
                    }
                }
            }
        }) {
            Scaffold(modifier = Modifier.imePadding(), topBar = {
                TopAppBar(title = {
                    Column {
                        Text(if (page == Page.CHAT) get("name","NEXUS AI") else tr(page.ru,page.uk,page.en),
                            fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(if (mic) "● MIC" else "● OFFLINE   /   ARM64",fontSize = 10.sp,
                            letterSpacing = 1.sp,color = if (mic) scheme.error else scheme.primary)
                    }
                }, navigationIcon = { Ic(Icons.Rounded.Menu,tr("Меню","Меню","Menu")) { scope.launch { drawer.open() } } },
                    actions = {
                        if (busy) Ic(Icons.Rounded.Close,tr("Стоп","Стоп","Stop")) { stop() }
                        else {
                            Ic(Icons.Rounded.Add,tr("Новый чат","Новий чат","New chat")) { select(0) }
                            Ic(voiceIcon,"Голос") { jump(Page.VOICE) }
                        }
                    })
            }) { pad ->
                Column(Modifier.fillMaxSize().padding(pad)) {
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (imported > 0) Hint((imported shr 20).toString() + " MiB")
                    if (status.isNotBlank()) Row(Modifier.padding(horizontal = 16.dp),verticalAlignment = Alignment.CenterVertically) {
                        Text(status,Modifier.weight(1f),color = if (phase == Phase.ERROR) scheme.error else scheme.primary,maxLines = 4)
                        Ic(Icons.Rounded.Close,"OK") { status = "" }
                    }
                    key(page) {
                        if (page == Page.CHAT) ChatScreen(vm)
                        else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            when (page) {
                                Page.CHATS -> History(vm)
                                Page.VOICE -> VoiceScreen(vm)
                                Page.TOOLS -> Utilities(vm)
                                Page.OCR -> Scanner(vm)
                                Page.MAP -> Maps(vm)
                                Page.SETTINGS -> Settings(vm)
                                Page.MODELS -> Models(vm)
                                Page.MEMORY -> Memory(vm)
                                Page.LIBRARY -> Study(vm)
                                Page.TEST -> Tests(vm)
                                else -> Unit
                            }
                            Spacer(Modifier.height(32.dp))
                        }
                    }
                }
            }
        }
    }
}

