package de.westnordost.streetcomplete.aviv.longform

import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryAdd
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapEntryDelete
import de.westnordost.streetcomplete.quests.answerAppliedTo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LongFormTest {

    private val questions = SPIKE_LONG_FORM.elements.single().questions

    @Test fun `parses the spike schema including both dependency shapes`() {
        assertEquals(365, SPIKE_LONG_FORM.recencyPeriodInDays)
        assertEquals(listOf(LongFormDependency(1, listOf("other"))), questions[1].dependencies)
        assertEquals(listOf("pole", "vegetation", "parked_cars"), questions[4].dependencies.single().requiredValues)
        // an unquoted number as required value
        assertEquals(listOf("3"), questions[5].dependencies.single().requiredValues)
        assertEquals(LongFormQuestionKind.Unknown, questions[6].kind)
        assertTrue(questions[0].dependencies.isEmpty())
    }

    @Test fun `seeds answers from tags`() {
        val seeded = questions.seedAnswers(mapOf("surface" to "asphalt", "ext:gig_obstructions" to "pole;vegetation"))
        assertEquals(listOf("asphalt"), seeded[1])
        assertEquals(listOf("pole", "vegetation"), seeded[4])
        assertNull(seeded[3])
    }

    @Test fun `dependent questions are hidden until their condition is met`() {
        assertEquals(setOf(1, 3, 4, 7), questions.visibleQuestionIds(emptyMap()))
        assertTrue(2 in questions.visibleQuestionIds(mapOf(1 to listOf("other"))))
        assertTrue(5 in questions.visibleQuestionIds(mapOf(4 to listOf("none", "pole"))))
        assertFalse(5 in questions.visibleQuestionIds(mapOf(4 to listOf("none"))))
    }

    @Test fun `hiding cascades down a chain of dependencies`() {
        val answers = mapOf(4 to listOf("pole"), 5 to listOf("3"))
        assertTrue(6 in questions.visibleQuestionIds(answers))
        // deselecting the obstruction hides 5, and therefore also 6
        val visible = questions.visibleQuestionIds(answers + (4 to listOf("none")))
        assertFalse(5 in visible)
        assertFalse(6 in visible)
    }

    @Test fun `numeric validation`() {
        val width = questions[2]
        assertNull(width.numericError(""))
        assertNull(width.numericError("36"))
        assertEquals(NumericError.NotANumber, width.numericError("abc"))
        assertEquals(NumericError.TooSmall, width.numericError("5"))
        assertEquals(NumericError.TooLarge, width.numericError("300"))
        assertTrue(questions.hasErrors(mapOf(3 to listOf("5"))))
        assertFalse(questions.hasErrors(mapOf(3 to listOf("36"))))
    }

    @Test fun `only changed answers are submitted`() {
        val seeded = questions.seedAnswers(mapOf("surface" to "asphalt", "width" to "36"))
        val changes = questions.tagChanges(seeded, seeded + (3 to listOf("48")))
        assertEquals(mapOf("width" to "48"), changes)
    }

    @Test fun `multiple choice compares as a set`() {
        val seeded = mapOf(4 to listOf("pole", "vegetation"))
        assertEquals(emptyMap(), questions.tagChanges(seeded, mapOf(4 to listOf("vegetation", "pole")), recheckEnabled = false))
    }

    @Test fun `an answer emptied again is no change`() {
        // e.g. a choice selected and deselected again, or text typed and deleted again
        val seeded = questions.seedAnswers(mapOf("surface" to "asphalt"))
        assertEquals(emptyMap(), questions.tagChanges(seeded, seeded + (4 to emptyList()), recheckEnabled = false))
        assertEquals(emptyMap(), questions.tagChanges(seeded, seeded + (7 to listOf("")), recheckEnabled = false))
    }

    @Test fun `clearing an answer removes the tag`() {
        val seeded = questions.seedAnswers(mapOf("width" to "36"))
        assertEquals(mapOf("width" to null), questions.tagChanges(seeded, seeded + (3 to listOf(""))))
    }

    @Test fun `an answer that became hidden is removed but kept in the form state`() {
        val tags = mapOf("surface" to "other", "ext:gig_surface_other" to "gravel")
        val seeded = questions.seedAnswers(tags)
        val current = seeded + (1 to listOf("concrete"))
        assertEquals(
            mapOf("surface" to "concrete", "ext:gig_surface_other" to null),
            questions.tagChanges(seeded, current)
        )
        // switching back before submitting restores the typed text: nothing changed
        assertEquals(listOf("gravel"), current[2])
    }

    @Test fun `recheck resubmits all answers when nothing changed and everything is answered`() {
        val tags = mapOf("surface" to "asphalt", "width" to "36", "ext:gig_obstructions" to "none")
        val seeded = questions.seedAnswers(tags)
        assertEquals(
            mapOf("surface" to "asphalt", "width" to "36", "ext:gig_obstructions" to "none"),
            questions.tagChanges(seeded, seeded)
        )
        assertEquals(emptyMap(), questions.tagChanges(seeded, seeded, recheckEnabled = false))
    }

    @Test fun `no recheck while a visible question is unanswered`() {
        val seeded = questions.seedAnswers(mapOf("surface" to "asphalt"))
        assertEquals(emptyMap(), questions.tagChanges(seeded, seeded))
    }

    @Test fun `unanswered questions`() {
        assertTrue(questions.hasUnansweredQuestions(mapOf("surface" to "asphalt")))
        assertFalse(questions.hasUnansweredQuestions(
            mapOf("surface" to "asphalt", "width" to "36", "ext:gig_obstructions" to "none")
        ))
    }

    @Test fun `applies the answer to the tags`() {
        val questType = AddLongForm(SPIKE_LONG_FORM.elements.single(), 365)
        assertEquals(
            setOf(StringMapEntryAdd("width", "48"), StringMapEntryDelete("surface", "asphalt")),
            questType.answerAppliedTo(
                LongFormAnswer(mapOf("width" to "48", "surface" to null)),
                mapOf("surface" to "asphalt")
            )
        )
    }
}
