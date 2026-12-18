package com.forge.ai

import com.forge.ai.domain.tools.MathExpressionEvaluator
import com.forge.ai.domain.tools.UtilityRunnerTool
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskAndEvalToolsTest {

    @Test
    fun `math evaluator handles precedence and parentheses`() {
        val result = MathExpressionEvaluator.evaluate("2 + 3 * (4 + 6) - 5^2")
        assertEquals(7.0, result, 0.0001)
    }

    @Test
    fun `utility runner formats json and rejects invalid json`() = runTest {
        val tool = UtilityRunnerTool()
        val ok = tool.execute(buildJsonObject {
            put("op", "format_json")
            put("input", "{\"a\":1,\"b\":[2,3]}")
        })
        assertFalse(ok.isError)
        assertTrue(ok.output.contains("\"a\": 1"))

        val bad = tool.execute(buildJsonObject {
            put("op", "format_json")
            put("input", "{not json")
        })
        assertTrue(bad.isError)
    }
}
