package io.github.sotsuba.yotsubastp.res

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Every vector drawable's pathData must parse on old devices. Android 12's native PathParser reads "01" as one
 * number, so SVG-style packed arc flags ("a2 2 0 01-2-2") leave an arc short of its 7 numbers and crash inflation
 * (the checkout screen crashed on ic_wallet). Here each command's numbers are counted the same way.
 */
class VectorPathTest {
    private val number = Regex("[-+]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?")
    private val perCommand = mapOf(
        'M' to 2, 'L' to 2, 'T' to 2, 'H' to 1, 'V' to 1, 'C' to 6, 'S' to 4, 'Q' to 4, 'A' to 7, 'Z' to 0,
    )

    @Test
    fun `every path command has a whole number of argument groups`() {
        val files = File("src/main/res").walkTopDown().filter { it.isFile && it.extension == "xml" && it.parentFile.name.startsWith("drawable") }.toList()
        assertTrue("no drawables found", files.isNotEmpty())
        val problems = files.flatMap { file ->
            Regex("pathData=\"([^\"]*)\"").findAll(file.readText()).mapNotNull { match ->
                problemIn(match.groupValues[1])?.let { "${file.name}: $it" }
            }.toList()
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    private fun problemIn(path: String): String? {
        Regex("([A-Za-z])([^A-Za-z]*)").findAll(path).forEach { m ->
            val command = m.groupValues[1][0]
            val size = perCommand[command.uppercaseChar()] ?: return "unknown command '$command'"
            val count = number.findAll(m.groupValues[2]).count()
            val ok = if (size == 0) count == 0 else count > 0 && count % size == 0
            if (!ok) return "'$command' has $count numbers (needs a multiple of $size): ${m.value.trim()}"
        }
        return null
    }
}
