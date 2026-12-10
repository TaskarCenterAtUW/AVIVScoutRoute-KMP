package de.westnordost.streetcomplete.aviv.longform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AutoCaptureTest {
    private val questions = longFormJson.decodeFromString<LongFormElement>("""
        {"element_type":"X","quest_query":"ways with (a=b)","quests":[
          {"quest_id":1,"quest_type":"ExclusiveChoice","quest_tag":"surface",
           "quest_answer_choices":[{"value":"asphalt"},{"value":"concrete"}]},
          {"quest_id":2,"quest_type":"AutoCapture","quest_tag":"ext:scan",
           "auto_capture_attributes":{"ac_width":"width","ac_cross_slope":"ext:cross_slope"}}
        ]}
    """).questions

    @Test fun `parses AutoCapture questions`() {
        assertEquals(LongFormQuestionKind.AutoCapture, questions[1].kind)
        assertEquals(mapOf("ac_width" to "width", "ac_cross_slope" to "ext:cross_slope"), questions[1].autoCaptureAttributes)
    }

    @Test fun `captures round trip`() {
        val tags = mapOf("width" to "1.5", "ext:cross_slope" to "2.1")
        assertEquals("ext:cross_slope=2.1|width=1.5", encodeCapture(tags))
        assertEquals(tags, decodeCapture(encodeCapture(tags)))
    }

    @Test fun `AutoCapture is not pre-filled`() {
        assertEquals(mapOf(1 to listOf("asphalt")), questions.seedAnswers(mapOf("surface" to "asphalt", "ext:scan" to "1")))
    }

    @Test fun `captures are submitted as comma separated values per tag`() {
        val current = mapOf(2 to listOf(
            encodeCapture(mapOf("width" to "1.5", "ext:cross_slope" to "2.1")),
            encodeCapture(mapOf("width" to "1.6")),
        ))
        assertEquals(
            mapOf("width" to "1.5,1.6", "ext:cross_slope" to "2.1", "ext:autoCapture:ignored" to "no"),
            questions.tagChanges(emptyMap(), current, autoCaptureSupported = true),
        )
    }

    @Test fun `skipped AutoCapture is marked as ignored only together with other changes`() {
        assertEquals(
            mapOf("surface" to "asphalt", "ext:autoCapture:ignored" to "yes"),
            questions.tagChanges(emptyMap(), mapOf(1 to listOf("asphalt")), autoCaptureSupported = true),
        )
        assertEquals(emptyMap(), questions.tagChanges(emptyMap(), emptyMap(), autoCaptureSupported = true))
        assertEquals(
            mapOf("surface" to "asphalt"),
            questions.tagChanges(emptyMap(), mapOf(1 to listOf("asphalt")), autoCaptureSupported = false),
        )
    }

    @Test fun `AutoCapture only blocks devices that can run it`() {
        val tags = mapOf("surface" to "asphalt")
        assertFalse(questions.hasUnansweredQuestions(tags, autoCaptureSupported = false))
        assertTrue(questions.hasUnansweredQuestions(tags, autoCaptureSupported = true))
        assertFalse(questions.hasUnansweredQuestions(tags + ("ext:cross_slope" to "3"), autoCaptureSupported = true))
        assertTrue(questions.hasUnansweredQuestions(tags + ("width" to ""), autoCaptureSupported = true))
    }
}
