package de.westnordost.streetcomplete.aviv.update

import de.westnordost.streetcomplete.aviv.workspace.Environment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

class AppUpdateTest {
    @Test fun `compares versions number by number`() {
        assertTrue(compareVersions("2.0.9", "2.0.10") < 0)
        assertTrue(compareVersions("2.1.0", "2.0.10") > 0)
        assertTrue(compareVersions("10.0", "9.9.9") > 0)
        assertEquals(0, compareVersions("2.0.0", "2.0.0"))
        assertEquals(0, compareVersions("2.0", "2.0.0"))
        assertEquals(0, compareVersions(" 2.1-beta", "2.1"))
    }

    @Test fun `required below the minimum, optional below the latest`() {
        val versions = AppVersions(minRequiredVersion = "2.0.0", latestVersion = "2.1.0")
        assertEquals(AppUpdate.Required, appUpdateFor("1.9.9", versions))
        assertEquals(AppUpdate.Optional, appUpdateFor("2.0.0", versions))
        assertEquals(AppUpdate.Optional, appUpdateFor("2.0.5", versions))
        assertEquals(AppUpdate.None, appUpdateFor("2.1.0", versions))
        assertEquals(AppUpdate.None, appUpdateFor("2.2", versions))
        assertEquals(AppUpdate.None, appUpdateFor("1.0", null))
    }

    @Test fun `parses the config of the platform`() {
        val config = parseAppUpdateConfig(CONFIG, "android")
        assertEquals(AppVersions("2.0.0", "2.0.1"), config[Environment.PROD])
        assertEquals(AppVersions("2.0.2", "2.0.3"), config[Environment.STAGE])
        assertEquals(null, config[Environment.DEV])

        assertEquals(AppVersions("1.2.12", "1.2.13"), parseAppUpdateConfig(CONFIG, "ios")[Environment.PROD])
    }

    @Test fun `missing platform means no versions`() {
        assertEquals(emptyMap(), parseAppUpdateConfig(CONFIG, "desktop"))
    }

    @Test fun `invalid config fails`() {
        assertFails { parseAppUpdateConfig("<html>", "android") }
        assertFails { parseAppUpdateConfig("""{"android":{"prod":{"latest_version":"1"}}}""", "android") }
    }

    private companion object {
        const val CONFIG = """
            {
              "ios": { "prod": { "min_required_version": "1.2.12", "latest_version": "1.2.13" } },
              "android": {
                "prod": { "min_required_version": "2.0.0", "latest_version": "2.0.1" },
                "stage": { "min_required_version": "2.0.2", "latest_version": "2.0.3", "note": "ignored" },
                "qa": { "min_required_version": "9", "latest_version": "9" }
              }
            }
        """
    }
}
