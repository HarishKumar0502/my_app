package com.mylife.ai.assistant

import com.mylife.ai.nlu.AssistantIntent
import com.mylife.ai.nlu.IntentType
import com.mylife.ai.nlu.RuleBasedIntentParser
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class AssistantControllerTest {
    private class RecordingExecutor : ActionExecutor {
        val executed = mutableListOf<AssistantIntent>()
        override suspend fun execute(intent: AssistantIntent): String {
            executed += intent
            return if (intent.type == IntentType.ADD_TASK) "Task saved." else "Done."
        }
    }

    private val parser = RuleBasedIntentParser { LocalDateTime.of(2026, 12, 6, 18, 0) }

    @Test fun specConversationConfirmsThenSaves() = runTest {
        val exec = RecordingExecutor()
        val c = AssistantController(parser, exec)
        assertEquals("Vanakkam! Naan Friday. Enna pannanum?", c.greeting())
        assertEquals("Tomorrow morning meeting task add pannava?", c.handle("Naalaiku morning meeting task add pannu"))
        assertTrue(exec.executed.isEmpty())
        assertEquals("Task saved.", c.handle("Yes"))
        assertEquals(1, exec.executed.size)
        assertNull(c.pending)
    }

    @Test fun noCancelsPendingAction() = runTest {
        val exec = RecordingExecutor()
        val c = AssistantController(parser, exec)
        c.handle("erase all data")
        assertEquals("Sari, cancel pannitten.", c.handle("venam"))
        assertTrue(exec.executed.isEmpty())
    }

    @Test fun nonSensitiveActionRunsImmediately() = runTest {
        val exec = RecordingExecutor()
        val c = AssistantController(parser, exec)
        assertEquals("Done.", c.handle("torch podu"))
        assertEquals(IntentType.FLASHLIGHT, exec.executed.single().type)
    }

    @Test fun maliciousModelOutputIsRejected() = runTest {
        val exec = RecordingExecutor()
        val logs = mutableListOf<String>()
        val c = AssistantController(parser, exec, { logs += it }) { """{"intent":"run_shell","params":{"cmd":"reboot"}}""" }
        c.handle("something the rules do not understand")
        assertTrue(exec.executed.isEmpty())
        assertTrue(logs.any { it.startsWith("rejected model output") })
    }

    @Test fun validModelOutputStillNeedsConfirmation() = runTest {
        val exec = RecordingExecutor()
        val c = AssistantController(parser, exec) { """{"intent":"delete_task","params":{"query":"gym"}}""" }
        assertEquals("\"gym\" task-a delete pannava?", c.handle("gym thing ah thookidu"))
        assertTrue(exec.executed.isEmpty())
    }

    @Test fun plainTextFromLocalAiIsSpokenNotExecuted() = runTest {
        val exec = RecordingExecutor()
        val c = AssistantController(parser, exec) { "Chennai la ippo mazhai varudhu nu theriyala, weather app paarunga." }
        assertEquals("Chennai la ippo mazhai varudhu nu theriyala, weather app paarunga.", c.handle("chennai weather eppadi"))
        assertTrue(exec.executed.isEmpty())
    }

    @Test fun fencedJsonFromLocalAiIsValidated() = runTest {
        val exec = RecordingExecutor()
        val c = AssistantController(parser, exec) { """```json {"intent":"play_media","params":{"query":"ilaiyaraaja hits","app":"youtube"}} ```""" }
        assertEquals("Done.", c.handle("raja sir melodies kekkanum"))
        assertEquals(IntentType.PLAY_MEDIA, exec.executed.single().type)
    }

    @Test fun bareWakeWordGetsAPrompt() = runTest {
        val exec = RecordingExecutor()
        val c = AssistantController(parser, exec)
        assertEquals("Yes boss, sollunga.", c.handle("Hey Friday"))
        assertTrue(exec.executed.isEmpty())
    }

    @Test fun songPlaysWithoutConfirmation() = runTest {
        val exec = RecordingExecutor()
        val c = AssistantController(parser, exec)
        assertEquals("Done.", c.handle("YouTube la Anirudh song podu"))
        assertEquals("anirudh song", exec.executed.single()["query"])
    }
}
