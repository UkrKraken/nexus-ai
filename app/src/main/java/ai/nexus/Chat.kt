package ai.nexus

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import org.commonmark.node.Node
import org.commonmark.node.Code
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Emphasis
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.ListItem
import org.commonmark.node.HardLineBreak
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.HtmlInline
import org.commonmark.node.HtmlBlock
import org.commonmark.ext.gfm.tables.*
import org.commonmark.parser.Parser
import kotlinx.coroutines.flow.first

private val parser = Parser.builder().extensions(listOf(TablesExtension.create())).build()
private fun AnnotatedString.Builder.render(n: Node) {
    fun children() {
        var node = n.firstChild
        while (node != null) { render(node); node = node.next }
    }
    when (n) {
        is org.commonmark.node.Text -> append(n.literal)
        is Code -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(n.literal) }
        is FencedCodeBlock -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = Color(0x206666AA))) { append(n.literal) }
        is IndentedCodeBlock -> append(n.literal)
        is Emphasis -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { children() }
        is StrongEmphasis, is org.commonmark.node.Heading -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { children() }
        is ListItem -> { append("• "); children() }
        is HardLineBreak, is SoftLineBreak -> appendLine()
        is HtmlInline -> append(n.literal)
        is HtmlBlock -> append(n.literal)
        else -> children()
    }
    if (n is TableCell) append("  │  ")
    if (n is TableRow || n is org.commonmark.node.Paragraph || n is org.commonmark.node.Heading) appendLine()
}
@Composable fun ChatScreen(vm: Assistant) = with(vm) {
    val rows by remember(current) { dao.messages(current) }.collectAsState(emptyList())
    val list = rememberLazyListState()
    val clip = LocalClipboardManager.current
    LaunchedEffect(rows.size, stream.length) {
        if (rows.isNotEmpty()) list.scrollToItem(if (stream.isNotEmpty()) rows.size else rows.lastIndex)
    }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(),state = list,contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (rows.isEmpty()) item {
                Spacer(Modifier.height(22.dp))
                Box(Modifier.size(68.dp).background(Brush.linearGradient(listOf(Color(0xFF5144EA),Color(0xFF967BF4))), RoundedCornerShape(24.dp)),
                    contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Star,null,Modifier.size(32.dp),Color.White) }
                Spacer(Modifier.height(20.dp))
                Text(tr("С чего начнём?","З чого почнемо?","Where shall we start?"),style = MaterialTheme.typography.headlineMedium,fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text(tr("Данные остаются на устройстве. Чат работает без сети.","Дані залишаються на пристрої. Чат працює офлайн.","Your data stays on this device. Chat works offline."))
                Spacer(Modifier.height(22.dp))
                Panel {
                    Heading(if (pack("llm")==null) tr("Добавьте модель","Додайте модель","Add a model") else pack("llm")!!.key)
                    Hint(tr("Импортируйте GGUF, затем проверьте в диагностике. Голос и карты можно настроить позже.",
                        "Імпортуйте GGUF і запустіть діагностику. Голос і мапи за бажанням.",
                        "Import GGUF, then run diagnostics. Voice and maps are optional."))
                    Actions {
                        Button(onClick = { page = Page.MODELS }) { Text(tr("Модели","Моделі","Models")) }
                        Btn(tr("Проверить","Перевірити","Test")) { page = Page.TEST }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Actions {
                    Btn("∑  (12 + 3)²") { draft = "=(12+3)^2" }
                    Btn(tr("Который час?","Яка година?","What time is it?")) { draft = "/time" }
                    Btn(tr("Библиотека","Бібліотека","Library")) { page = Page.LIBRARY }
                }
            }
            items(rows, key = { it.id }) { m ->
                val user = m.role == "user"
                Column(Modifier.fillMaxWidth(),horizontalAlignment = if (user) Alignment.End else Alignment.Start) {
                    Surface(shape = RoundedCornerShape(18.dp),color = if (user) MaterialTheme.colorScheme.primaryContainer else Color.Transparent) {
                        SelectionContainer {
                            val text = remember(m) { if (user) AnnotatedString(m.body) else buildAnnotatedString { render(parser.parse(m.body)) } }
                            Text(text,Modifier.padding(if (user) 14.dp else 0.dp))
                        }
                    }
                    Row {
                        Ic(Icons.Rounded.Share,tr("Копировать","Копіювати","Copy")) { clip.setText(AnnotatedString(m.body)) }
                        if (user) Ic(Icons.Rounded.Edit,tr("Редактировать как новый запрос","Редагувати як новий запит","Edit as new prompt")) { draft = m.body }
                        else if (m == rows.last() && rows.size > 1 && !busy)
                            Ic(Icons.Rounded.Refresh,tr("Повторить","Повторити","Regenerate")) { draft = rows[rows.lastIndex-1].body; send(m) }
                    }
                }
            }
            if (stream.isNotEmpty()) item { Text(stream + " ▍") }
        }
        if (attachment.isNotEmpty()) Btn("×  " + attachment.take(24)) { attachment = "" }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            Ic(Icons.Rounded.List,tr("Диалоги","Діалоги","Conversations")) { page = Page.CHATS }
            DocumentButton("+ " + tr("Файл","Файл","File"),vm,"attach")
            Ic(Icons.Rounded.Place,"Карты") { page = Page.MAP }
            Ic(Icons.Rounded.Build,tr("Инструменты","Інструменти","Tools")) { page = Page.TOOLS }
            Ic(Icons.Rounded.Settings,tr("Настройки","Налаштування","Settings")) { page = Page.SETTINGS }
        }
        Row(Modifier.padding(12.dp),verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(draft,{ draft = it.take(6000) },Modifier.weight(1f),maxLines = 5,
                shape = RoundedCornerShape(24.dp),placeholder = { Text(tr("Сообщение","Повідомлення","Message")) })
            Spacer(Modifier.width(8.dp))
            FilledIconButton(onClick = { if (busy) stop() else send() },modifier = Modifier.size(50.dp)) {
                Icon(if (busy) Icons.Rounded.Close else Icons.Rounded.Send,if (busy) tr("Стоп","Стоп","Stop") else tr("Отправить","Надіслати","Send"))
            }
        }
    }
}
@Composable fun History(vm: Assistant) = with(vm) {
    val all by remember { dao.chats() }.collectAsState(emptyList())
    var q by remember { mutableStateOf("") }
    Field(q,tr("Поиск по названию","Пошук за назвою","Search titles")) { q = it }
    Btn(tr("+ Новый чат","+ Новий чат","+ New chat"),!busy) { select(0) }
    all.filter { it.title.contains(q,true) }.forEach { chat -> key(chat.id) {
        var name by remember { mutableStateOf(chat.title) }
        Panel {
            Field(name,tr("Название","Назва","Title")) { name = it.take(64) }
            Actions {
                Btn(tr("Открыть","Відкрити","Open"),!busy) { select(chat.id) }
                Btn("✓",name.isNotBlank()) { launchTask { dao.rename(chat.copy(title=name)) } }
                listOf("md","txt","csv").forEach { ext ->
                    Btn(ext) { launchTask {
                        need("files")
                        val body = dao.messages(chat.id).first().joinToString("\n\n") {
                            when (ext) {
                                "csv" -> it.role + ",\"" + it.body.replace("\"","\"\"") + "\""
                                "md" -> "### " + it.role + "\n\n" + it.body
                                else -> it.role + "\n" + it.body
                            }
                        }
                        export = "nexus.$ext" to body
                    } }
                }
                Confirm(tr("Удалить","Видалити","Delete"),tr("Удалить диалог?","Видалити діалог?","Delete conversation?")) { launchTask { dao.drop(chat); if (current == chat.id) select(0) } }
            }
        }
    } }
}
