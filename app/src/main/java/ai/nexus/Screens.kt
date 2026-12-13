package ai.nexus

import android.Manifest
import android.app.ActivityManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*
import java.time.*
import kotlinx.coroutines.*

@Composable fun Models(vm: Assistant) = with(vm) {
    var sha by remember { mutableStateOf("") }
    Panel {
        Heading("Qwen · CPU / GGUF")
        Text("Qwen3 1.7B Q4_K_M · ≈ 1,1 ГБ\nQwen2.5 Instruct 0.5B / 1.5B · ≈ 0,4 / 1 ГБ")
        Hint("Только доверенные пакеты. Инструкции и лицензии в MODEL_SETUP.md. Загрузки по сети отключены.")
        Field(sha,"SHA-256 · необязательно") { sha = it.trim() }
        DocumentButton("GGUF",vm,"llm",sha)
    }
    Panel {
        Heading("Whisper · Piper · OCR · OSM")
        Hint("Whisper tiny / base multilingual, Piper в ZIP, tessdata 4.1.0, карты .nexusmap")
        Actions {
            listOf("asr" to "Whisper","voice" to "Piper","map" to tr("Карта","Мапа","Map"),"rus" to "rus","ukr" to "ukr","eng" to "eng").forEach {
                DocumentButton(it.second,vm,it.first,sha)
            }
        }
        Hint("Свободно " + (app.filesDir.usableSpace shr 20) + " MiB")
    }
    packs.forEach { p ->
        Panel {
            Heading(p.key)
            SelectionContainer { Hint((p.size shr 20).toString() + " MiB · SHA-256 " + p.sha) }
            Actions {
                Btn(if (pack(p.kind)==p) "✓" else tr("Выбрать","Вибрати","Select"),!busy) { choose(p) }
                Confirm(tr("Удалить","Видалити","Delete"),tr("Удалить пакет?","Видалити пакет?","Delete package?")) { launchTask {
                    if (p.kind=="map") clearRegion()
                    check(files.directory(p).deleteRecursively())
                    dao.drop(p)
                } }
            }
        }
    }
}
@Composable fun Settings(vm: Assistant) = with(vm) {
    @Composable fun choices(key: String, items: List<String>, default: String) {
        Actions { items.forEach { item ->
            FilterChip(selected = get(key,default)==item, onClick = { set(key,item) },label = { Text(item) })
        } }
    }
    Panel {
        Heading("Language · Tema")
        choices("language", listOf("ru","uk","en"), "ru")
        choices("theme", listOf("system","dark","light"), "system")
        Field(get("name","NEXUS AI"),tr("Имя","Ім’я","Name")) { set("name",it.take(24)) }
        Field(get("persona","Объясняй кратко"),tr("Стиль ответа","Стиль відповіді","Answer style"),4) { set("persona",it.take(260)) }
    }
    Panel {
        Heading(tr("Профиль CPU","Профіль CPU","CPU profile"))
        Actions {
            listOf(tr("Экономный","Економний","Saver"),tr("Баланс","Баланс","Balanced"),tr("Эксперимент","Експеримент","Experimental")).forEachIndexed { i, s ->
                Btn(s) {
                    set("context",listOf("1024","2048","4096")[i])
                    set("threads",listOf("2","3","4")[i])
                    set("limit",listOf("128","256","512")[i])
                }
            }
        }
        Hint("Context")
        choices("context",listOf("1024","2048","4096"),"2048")
        Hint("Max tokens")
        choices("limit",listOf("64","128","256","512"),"256")
        Hint("Threads")
        choices("threads",listOf("1","2","3","4"),"3")
        Hint("Temperature")
        choices("temp",listOf("0.2","0.65","0.9"),"0.65")
        Hint("Top P")
        choices("top",listOf("0.7","0.9","1"),"0.9")
        Hint(tr("Скорость речи","Швидкість мовлення","Speed"))
        choices("speed",listOf("0.8","1","1.2"),"1")
        Hint(tr("Громкость","Гучність","Volume"))
        choices("volume",listOf("0.3","0.6","0.9","1"),"0.9")
        Toggle(tr("Системный офлайн-голос","Системний офлайн-голос","Offline system voice"),get("system")=="yes") { set("system",if (it) "yes" else "no") }
        Btn(tr("Тест голоса","Тест голосу","Test voice"),!busy) { launchTask { testSpeech() } }
    }
    Panel {
        Heading(tr("Копия чатов и памяти","Копія чатів і пам’яті","Chat and memory backup"))
        var pass by remember { mutableStateOf("") }
        val restorePicker = rememberLauncherForActivityResult(OpenDocument()) { uri ->
            uri?.let { val password = pass; pass = ""; launchTask { restore(it,password) } }
        }
        Hint(tr("Пустой пароль — открытый JSON. От 10 символов — AES-GCM. Восстановление добавляет записи, включая дубли.","Без пароля — відкритий JSON. Від 10 символів — AES-GCM. Відновлення додає записи, включаючи дублікати.","No password means plain JSON. Use 10+ characters for AES-GCM. Restore appends records, including duplicates."))
        OutlinedTextField(pass,{ pass = it.take(256) },singleLine = true,label = { Text(tr("Пароль","Пароль","Password")) },
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
        Actions {
            Confirm(tr("Создать","Створити","Create"),tr("Экспортировать чаты и память?","Експортувати чати й пам’ять?","Export chats and memory?")) {
                val password = pass
                pass = ""
                launchTask { backup(password) }
            }
            Confirm(tr("Восстановить","Відновити","Restore"),tr("Добавить записи из доверенной копии?","Додати записи з надійної копії?","Append records from a trusted backup?")) { restorePicker.launch(arrayOf("*/*")) }
        }
    }
    Confirm(tr("Стереть все данные","Стерти всі дані","Erase all data"),tr("Стереть историю, настройки, карты и модели?","Стерти історію, налаштування, мапи й моделі?","Erase history, settings, maps and models?")) {
        app.getSystemService(ActivityManager::class.java).clearApplicationUserData()
    }
}

@Composable fun VoiceScreen(vm: Assistant) = with(vm) {
    val request = rememberLauncherForActivityResult(RequestPermission()) { if (it) voice() else status = "Микрофон недоступен" }
    val pulse = if (mic || phase == Phase.SPEAKING) {
        rememberInfiniteTransition(label = "audio").animateFloat(.80f,1f,infiniteRepeatable(tween(850), RepeatMode.Reverse),label = "pulse").value
    } else .9f
    Column(Modifier.fillMaxWidth(),horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(208.dp)) {
            val r = size.minDimension * .43f * pulse
            drawCircle(Color(0x30564FE2),r * 1.13f)
            drawCircle(Brush.radialGradient(listOf(Color(0xFF9CF2F2),Color(0xFF786BF4),Color(0xFF36238F)),
                center = center * .7f,radius = r * 1.45f),r)
        }
        Heading(phase.name)
        Hint(speechMetrics)
    }
    if (pack("asr")==null) Btn(tr("Импорт Whisper","Імпорт Whisper","Import Whisper")) { page = Page.MODELS }
    Panel {
        Hint(tr("Полудуплекс · микрофон только на экране. До 25 с. Нажмите ещё раз для отправки или прервите ответ.","Напівдуплекс · мікрофон лише на екрані. До 25 с. Натисніть ще раз для надсилання або зупиніть відповідь.","Half-duplex · mic only while visible. Up to 25 s. Tap again to send or stop to interrupt."))
        Toggle("Hands-free",handsFree) { handsFree = it }
        Toggle(tr("Без звука","Без звуку","Mute"),mute) { mute = it; if (it && phase==Phase.SPEAKING) stop() }
        Actions {
            Button(onClick = { if (mic) finishListening = true else request.launch(Manifest.permission.RECORD_AUDIO) },
                enabled = mic || !busy) { Text(if (mic) tr("Отправить","Надіслати","Send") else tr("Говорить","Говорити","Speak")) }
            Btn(tr("Стоп","Стоп","Stop"),busy) { stop() }
            Btn(tr("Тест TTS","Тест TTS","Test TTS"),!busy) { launchTask { testSpeech() } }
        }
    }
    val messages by remember(current) { dao.messages(current) }.collectAsState(emptyList())
    Text(stream.ifBlank { messages.lastOrNull()?.body.orEmpty() }.takeLast(1200))
}

@Composable fun Memory(vm: Assistant) = with(vm) {
    val all by remember { dao.memories() }.collectAsState(emptyList())
    var edit by remember { mutableStateOf(Memo("Факт","")) }
    Panel {
        Toggle(tr("Учитывать память","Враховувати пам’ять","Use memory"),enabled("memory")) { on -> launchTask { dao.save(result("memory").copy(disabled = !on)) } }
        Hint("Только подтверждённые вами записи. Не вводите секреты. Удаление записи не меняет историю чата.")
        Actions {
            listOf("Факт","Выбор","Вывод").forEach {
                FilterChip(edit.kind==it,{ edit = edit.copy(kind=it) }, { Text(it) })
            }
        }
        Field(edit.body,tr("Запись","Запис","Entry"),4) { edit = edit.copy(body = it.take(500)) }
        Btn(tr("Сохранить","Зберегти","Save"),edit.body.isNotBlank() && enabled("memory")) {
            launchTask { dao.save(edit); edit = Memo("Факт","") }
        }
    }
    all.forEach { m -> Panel {
        Hint(m.kind)
        Text(m.body)
        Actions {
            Btn(tr("Изменить","Змінити","Edit")) { edit = m }
            Confirm(tr("Удалить","Видалити","Delete"),tr("Удалить запись?","Видалити запис?","Delete entry?")) { launchTask { dao.drop(m) } }
        }
    } }
}

@Composable fun Study(vm: Assistant) = with(vm) {
    val docs by remember { dao.docs() }.collectAsState(emptyList())
    var q by remember { mutableStateOf("") }
    Panel {
        Field(subject,tr("Предмет · пусто для всех","Предмет · порожньо для всіх","Subject · empty for all")) { subject = it.take(48); hits = emptyList() }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            listOf("Математика","Українська","English","История","Физика","Биология","Python","C++","Java").forEach {
                Btn(it) { subject = it; hits = emptyList() }
            }
        }
        DocumentButton("+ TXT, MD, PDF, CSV, DOCX, HTML",vm,"doc")
        Field(q,tr("Тема или решение","Тема або розв’язок","Topic or solution"),4) { q = it; hits = emptyList() }
        Actions {
            Btn(tr("Найти","Знайти","Find"),q.isNotBlank()) { launchTask {
                need("rag")
                hits = library.search(q,subject)
                if (hits.isEmpty()) status = "Нет источников"
            } }
            listOf(tr("Объясни по шагам","Поясни покроково","Explain step by step"),tr("Подсказка","Підказка","Hint"),tr("Проверь решение","Перевір розв’язок","Check solution"),tr("Карточки","Картки","Flashcards"),tr("Тест","Тест","Test"),tr("Конспект","Конспект","Summary")).forEach { mode ->
                Btn(mode,q.isNotBlank()) {
                    draft = "$mode · $subject. Используй материалы библиотеки, укажи, если их нет. $q"
                    page = Page.CHAT
                }
            }
        }
        Hint("Модель может ошибаться. Код не исполняется. Поиск по словам, без embeddings.")
    }
    hits.forEach { Panel { Heading(it.source()); Text(it.body) } }
    docs.filter { subject.isBlank() || it.subject==subject }.forEach { doc ->
        Panel {
            Heading(doc.name)
            Hint(doc.subject)
            Actions {
                Btn(tr("Индексировать","Індексувати","Reindex")) { launchTask { need("rag"); library.index(doc,dao.chunks(doc.id).map { it.page to it.body }) } }
                Confirm(tr("Удалить","Видалити","Delete"),tr("Удалить документ и индекс?","Видалити документ та індекс?","Delete document and index?")) { launchTask { dao.drop(doc); hits = emptyList() } }
            }
        }
    }
}
@Composable fun Scanner(vm: Assistant) = with(vm) {
    val camera = rememberLauncherForActivityResult(TakePicturePreview()) { if (it!=null) { picture = it; scan = "" } }
    Panel {
        Hint("Tesseract · " + get("ocrLang","rus") + " · язык выбирается в моделях. Камера возвращает уменьшенное фото.")
        Actions {
            DocumentButton(tr("Фото","Фото","Photo"),vm,"image")
            Btn(tr("Камера","Камера","Camera")) { runCatching { camera.launch(null) }.onFailure { status = tr("Камера недоступна","Камера недоступна","Camera unavailable") } }
        }
        picture?.let { bmp ->
            Image(bmp.asImageBitmap(),tr("Фото","Фото","Photo"), Modifier.fillMaxWidth().height(220.dp))
            Actions {
                Btn("↻") { picture = Bitmap.createBitmap(bmp,0,0,bmp.width,bmp.height, Matrix().apply { postRotate(90f) },true) }
                Btn(tr("Обрезать 10%","Обрізати 10%","Crop 10%"),bmp.width>10 && bmp.height>10) {
                    picture = Bitmap.createBitmap(bmp,bmp.width/10,bmp.height/10,bmp.width*8/10,bmp.height*8/10)
                }
                Btn("OCR",!busy) { launchTask {
                    need("ocr")
                    val lang = get("ocrLang","rus")
                    scan = ocr(bmp,files.directory(required(lang)),lang)
                } }
            }
        }
        Field(scan,tr("Распознанный текст","Розпізнаний текст","Recognized text"),10) { scan = it }
        Actions {
            Btn(tr("В чат","У чат","To chat"),scan.isNotBlank()) { draft = scan; page = Page.CHAT }
            Btn(tr("В библиотеку","До бібліотеки","To library"),scan.isNotBlank()) { launchTask { need("rag"); library.index(Doc("OCR",subject),listOf(1 to scan)); status="✓" } }
            Btn("TXT") { export = "scan.txt" to scan }
        }
    }
}
@Composable fun Utilities(vm: Assistant) = with(vm) {
    var input by remember { mutableStateOf("") }
    var output by remember { mutableStateOf("") }
    Panel {
        Heading(tr("Калькулятор","Калькулятор","Calculator"))
        Hint("sin(deg(30)), cos, tan, ln, sqrt, pi, ^ · 2 km to m")
        Field(input,tr("Выражение","Вираз","Expression")) { input = it.take(256); output="" }
        Text(output)
        Actions {
            Btn("=") { launchTask { need("calculator"); output = Calculator.calculate(input) } }
            Btn(tr("Объяснить","Пояснити","Explain"),output.isNotEmpty()) { draft = "Объясни по шагам: $input = $output"; page = Page.CHAT }
        }
    }
    val all by remember { dao.reminders() }.collectAsState(emptyList())
    val permission = rememberLauncherForActivityResult(RequestPermission()) {
        status = if (it) "Подтвердите напоминание" else "Уведомления запрещены"
    }
    Panel {
        Heading(tr("Напоминания","Нагадування","Reminders"))
        Hint("Локальное время · " + ZoneId.systemDefault() + " · Android может задержать уведомление")
        Field(reminderText,tr("Текст","Текст","Text"),3) { reminderText = it.take(260) }
        Field(date,"YYYY-MM-DD HH:mm") { date = it.take(16) }
        Toggle(tr("Каждый день","Щодня","Daily"),daily) { daily = it }
        Btn(tr("Подтвердить","Підтвердити","Confirm"),!busy) {
            if (Build.VERSION.SDK_INT >= 33 && !app.notificationsAllowed()) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else launchTask { remind() }
        }
        if (editing!=null) Btn("Отменить правку") { editing = null; reminderText = "" }
    }
    all.forEach { r -> Panel {
        Text(r.body)
        val stamp = Instant.ofEpochMilli(r.due).atZone(ZoneId.systemDefault()).format(dateFormat)
        Hint(stamp + if (r.daily) " ↻" else "")
        Actions {
            Btn(tr("Изменить","Змінити","Edit")) { editing = r; date = stamp; daily = r.daily; reminderText = r.body }
            Btn(tr("Отменить","Скасувати","Cancel")) { launchTask { cancelReminder(r) } }
        }
    } }
}

@Composable fun Tests(vm: Assistant) = with(vm) {
    var info by remember { mutableStateOf("") }
    LaunchedEffect(busy) { info = withContext(Dispatchers.IO) { device() } }
    Panel {
        Text(info)
        Hint(metrics + "\n" + speechMetrics)
        Actions {
            Btn("JSON",!busy) { launchTask { export = "diagnostics.json" to report() } }
            Btn("TXT",!busy) { launchTask { export = "diagnostics.txt" to report() } }
        }
        Hint("ASR: произнесите фразу. GPS: выйдите на открытое место. Hands-free: два цикла вручную. PASS относится только к проверке в журнале.")
    }
    modules.forEach { module -> key(module) {
        val c = result(module)
        val permissions = rememberLauncherForActivityResult(RequestMultiplePermissions()) { diagnose(module) }
        Panel {
            Heading(module + "   ·   " + c.status)
            Hint(c.ms.toString() + " ms  " + c.note + "   " + c.manual)
            Actions {
                Btn(tr("Тест","Тест","Test"),!busy && !c.disabled) {
                    when (module) {
                        "gps" -> permissions.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION))
                        "asr" -> permissions.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                        else -> diagnose(module)
                    }
                }
                Btn(if (c.disabled) tr("Включить","Увімкнути","Enable") else tr("Отключить","Вимкнути","Disable"),!busy && module !in listOf("privacy","resources")) {
                    launchTask { dao.save(c.copy(disabled = !c.disabled)) }
                }
                listOf("✓","×").forEach { sign -> Btn("Вручную $sign",!busy) { launchTask { dao.save(c.copy(manual = "Manual $sign")) } } }
            }
        }
    } }
}
