package com.mylife.ai.assistant

import com.mylife.ai.nlu.AssistantIntent
import com.mylife.ai.nlu.IntentType
import com.mylife.ai.nlu.RuleBasedIntentParser
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class FollowUpAndSessionTest {
    private class FakeExecutor(var listed: String? = null) : ActionExecutor {
        val executed = mutableListOf<AssistantIntent>()
        override suspend fun execute(intent: AssistantIntent): String {
            executed += intent
            return "ok ${intent.type.wireName}"
        }
        override fun lastTaskTitle(): String? = listed
    }

    private val parser = RuleBasedIntentParser { LocalDateTime.of(2026, 12, 6, 18, 0) }

    @Test fun noteQuestionThenContent() = runTest {
        val exec = FakeExecutor()
        val c = AssistantController(parser, exec)
        assertEquals(RuleBasedIntentParser.NOTE_QUESTION, c.handle("note pannu"))
        assertTrue(c.awaitingAnswer)
        assertEquals("ok save_note", c.handle("gas booking number 1906"))
        assertEquals("gas booking number 1906", exec.executed.single()["text"])
        assertFalse(c.awaitingAnswer)
    }

    @Test fun noteQuestionCanBeCancelled() = runTest {
        val exec = FakeExecutor()
        val c = AssistantController(parser, exec)
        c.handle("note pannu")
        assertEquals("Sari, note venam.", c.handle("venam"))
        assertTrue(exec.executed.isEmpty())
    }

    @Test fun itMeansTheTaskJustAdded() = runTest {
        val exec = FakeExecutor()
        val c = AssistantController(parser, exec)
        c.handle("naalaiku gym task add pannu")
        c.handle("aama")
        assertEquals("\"gym\" task-a delete pannava?", c.handle("adha delete pannu"))
        c.handle("yes")
        assertEquals("gym", exec.executed.last()["query"])
    }

    @Test fun itMeansTheOnlyListedTask() = runTest {
        val exec = FakeExecutor(listed = "electricity bill")
        val c = AssistantController(parser, exec)
        c.handle("inniku enna task irukku")
        c.handle("adhu mudinjiduchu")
        assertEquals(IntentType.COMPLETE_TASK, exec.executed.last().type)
        assertEquals("electricity bill", exec.executed.last()["query"])
    }

    @Test fun itWithoutContextAsksInsteadOfGuessing() = runTest {
        val exec = FakeExecutor()
        val c = AssistantController(parser, exec)
        assertEquals("Endha task-nu sollunga.", c.handle("delete it"))
        assertTrue(exec.executed.isEmpty())
    }

    @Test fun shortFollowUpAfterTaskList() = runTest {
        val exec = FakeExecutor()
        val c = AssistantController(parser, exec)
        c.handle("inniku enna task irukku")
        c.handle("naalaiku?")
        assertEquals(IntentType.LIST_TASKS, exec.executed.last().type)
        assertEquals("tomorrow", exec.executed.last()["scope"])
    }

    @Test fun againRepeatsTheLastAction() = runTest {
        val exec = FakeExecutor()
        val c = AssistantController(parser, exec)
        c.handle("volume kammi pannu")
        c.handle("thirumba pannu")
        assertEquals(2, exec.executed.size)
        assertEquals("down", exec.executed.last()["direction"])
    }

    @Test fun resetForgetsTheConversation() = runTest {
        val exec = FakeExecutor()
        val c = AssistantController(parser, exec)
        c.handle("naalaiku gym task add pannu") // pending yes/no
        c.handle("volume kammi pannu".let { "venam" })
        c.handle("torch podu")
        assertTrue(c.recentTurns().isNotEmpty())
        c.handle("erase all data")
        c.resetSession()
        assertNull(c.pending)
        assertNull(c.lastIntent)
        assertNull(c.lastTask)
        assertTrue(c.recentTurns().isEmpty())
        assertEquals("Endha task-nu sollunga.", c.handle("adha delete pannu"))
    }

    @Test fun sessionMemoryIsBounded() = runTest {
        val c = AssistantController(parser, FakeExecutor())
        repeat(10) { c.handle("torch podu") }
        assertEquals(3, c.recentTurns().size)
    }

    @Test fun modelGuessedNoteIsConfirmedFirst() = runTest {
        val exec = FakeExecutor()
        val c = AssistantController(parser, exec) { """{"intent":"save_note","params":{"text":"amma birthday march 3"}}""" }
        assertEquals("\"amma birthday march 3\" nu note save pannava?", c.handle("amma birthday march 3 nyabagam vechuko"))
        assertTrue(exec.executed.isEmpty())
        c.handle("aama")
        assertEquals(IntentType.SAVE_NOTE, exec.executed.single().type)
    }

    @Test fun modelCannotAnswerOrDeclineCallsOrErase() = runTest {
        for (json in listOf("""{"intent":"reject_call"}""", """{"intent":"answer_call"}""", """{"intent":"erase_all_data"}""")) {
            val exec = FakeExecutor()
            val logs = mutableListOf<String>()
            val c = AssistantController(parser, exec, { logs += it }) { json }
            c.handle("something unusual happened")
            assertTrue(json, exec.executed.isEmpty())
            assertNull(json, c.pending)
            assertTrue(json, logs.any { it.startsWith("rejected model output") })
        }
    }

    @Test fun modelGetsRecentTurns() = runTest {
        var seen: List<Turn> = emptyList()
        val llm = object : FallbackUnderstanding {
            override suspend fun toIntentJson(utterance: String): String? = null
            override suspend fun toIntentJson(utterance: String, recent: List<Turn>): String? { seen = recent; return "Sari." }
        }
        val c = AssistantController(parser, FakeExecutor(), fallback = llm)
        c.handle("torch podu")
        c.handle("chennai weather eppadi")
        assertEquals("torch podu", seen.single().user)
    }

    @Test fun localAiAnswerTextIsNotLogged() = runTest {
        val logs = mutableListOf<String>()
        val c = AssistantController(parser, FakeExecutor(), { logs += it }) { "Secret plan details here." }
        c.handle("something unusual")
        assertFalse(logs.any { it.contains("Secret") })
    }
}
