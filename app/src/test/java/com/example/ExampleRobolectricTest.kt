package com.example

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ExampleRobolectricTest {

    @Test
    fun `strings xml declares VoicePilot Local app name`() {
        val candidates = listOf(
            File("src/main/res/values/strings.xml"),
            File("app/src/main/res/values/strings.xml")
        )
        val stringsFile = candidates.firstOrNull { it.exists() }
            ?: error("Could not locate strings.xml")
        val content = stringsFile.readText()
        assertTrue(content.contains("<string name=\"app_name\">VoicePilot Local</string>"))
    }
}
