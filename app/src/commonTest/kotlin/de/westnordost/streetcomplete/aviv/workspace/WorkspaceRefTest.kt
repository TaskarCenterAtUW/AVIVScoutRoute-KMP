package de.westnordost.streetcomplete.aviv.workspace

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class WorkspaceRefTest {
    @Test fun `round trip`() {
        for (env in Environment.entries) {
            val ref = WorkspaceRef(env, 42)
            assertEquals(ref, parseWorkspaceRef(ref.toString()))
        }
    }

    @Test fun `invalid values mean no workspace`() {
        assertNull(parseWorkspaceRef(null))
        assertNull(parseWorkspaceRef(""))
        assertNull(parseWorkspaceRef("DEV"))
        assertNull(parseWorkspaceRef("DEV:"))
        assertNull(parseWorkspaceRef("DEV:abc"))
        assertNull(parseWorkspaceRef("QA:42"))
        assertNull(parseWorkspaceRef(":42"))
    }

    @Test fun `database name differs per workspace and per environment`() {
        assertEquals("aviv_ws_dev_42.db", workspaceDatabaseName(WorkspaceRef(Environment.DEV, 42)))
        assertNotEquals(
            workspaceDatabaseName(WorkspaceRef(Environment.DEV, 42)),
            workspaceDatabaseName(WorkspaceRef(Environment.PROD, 42))
        )
        assertNotEquals(
            workspaceDatabaseName(WorkspaceRef(Environment.DEV, 42)),
            workspaceDatabaseName(WorkspaceRef(Environment.DEV, 43))
        )
    }

    @Test fun `database name is never one of the old app's`() {
        val names = Environment.entries.map { workspaceDatabaseName(WorkspaceRef(it, 1)) } +
            workspaceDatabaseName(null)
        for (old in listOf("aviv.db", "aviv_v2.db", "streetcomplete.db", "streetcomplete_v2.db")) {
            assert(old !in names)
        }
    }
}
