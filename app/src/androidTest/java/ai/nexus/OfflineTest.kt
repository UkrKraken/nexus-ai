package ai.nexus

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import kotlinx.coroutines.*
import org.junit.*

class OfflineTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun coldStartAndNavigation() {
        ui.onNodeWithText("С чего начнём?").assertExists()
        ui.onNodeWithContentDescription("Настройки").performClick()
        ui.onNodeWithText("Профиль CPU").assertExists()
        ui.onNodeWithContentDescription("Меню").performClick()
        ui.onAllNodesWithText("Диагностика").onFirst().performScrollTo().performClick()
        ui.onNodeWithText("JSON").assertExists()
        ui.activityRule.scenario.recreate()
        ui.onNodeWithText("JSON").assertExists()
    }
    @Test fun indexDeletionAndCascade() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ui.activity,LocalDb::class.java).build()
        try {
            val dao = db.records()
            dao.save(Memo("fact","Кристалл"))
            dao.drop(dao.memory("Кристалл").single())
            Assert.assertTrue(dao.memory("Кристалл").isEmpty())
            val id = dao.add(Doc("test","math"))
            dao.insert(listOf(Chunk(id,2,"Семь кубиков")))
            Assert.assertEquals(2,dao.hits("кубик*","math").single().page)
            dao.drop(Doc("test","math",id))
            Assert.assertTrue(dao.hits("кубик*","").isEmpty())
            Assert.assertTrue(dao.chunks(id).isEmpty())
        } finally { db.close() }
    }
    @Test fun nativeWhenInstalled() = runBlocking {
        val app = ui.activity.application as Nexus
        val vm = androidx.lifecycle.ViewModelProvider(ui.activity)[Assistant::class.java]
        val pack = vm.pack("llm")
        Assume.assumeNotNull(pack)
        var bytes = 0
        Cpu(app).generate(vm.files.data(pack!!),"Answer briefly","Hello",Params(limit = 12)) { bytes += it.size }
        Assert.assertTrue(bytes > 0)
    }
}
