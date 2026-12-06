package com.mylife.ai.nlu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IntentValidatorTest {
    private fun invalid(json: String) =
        assertTrue(json, IntentValidator.parseJson(json) is ValidationResult.Invalid)

    @Test fun acceptsWellFormedIntent() {
        val r = IntentValidator.parseJson("""{"intent":"add_task","params":{"title":"meeting","priority":"high"}}""")
        assertTrue(r is ValidationResult.Valid)
        assertEquals("meeting", (r as ValidationResult.Valid).intent["title"])
    }

    @Test fun roundTrip() {
        val i = AssistantIntent(IntentType.VOLUME, mapOf("direction" to "up"))
        assertEquals(ValidationResult.Valid(i), IntentValidator.parseJson(IntentValidator.toJson(i)))
    }

    @Test fun rejectsAnythingOutsideTheAllowlist() {
        invalid("""not json""")
        invalid("""["add_task"]""")
        invalid("""{"intent":"run_shell","params":{"cmd":"rm -rf /"}}""")
        invalid("""{"intent":"open_settings","params":{"page":"developer_options"}}""")
        invalid("""{"intent":"add_task","params":{"title":"x","exec":"y"}}""")
        invalid("""{"intent":"add_task","params":{"title":5}}""")
        invalid("""{"intent":"add_task","params":{}}""")
        invalid("""{"intent":"set_alarm","params":{"hour":"25"}}""")
        invalid("""{"intent":"dial","params":{"number":"*#06#"}}""")
        invalid("""{"intent":"volume","params":{"direction":"up"},"code":"x"}""")
    }
}
