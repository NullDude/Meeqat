package com.meeqat.prayer.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithText
import kotlinx.coroutines.flow.StateFlow

fun ComposeContentTestRule.onAllNodesWithTextFirst(text: String): SemanticsNodeInteraction =
    onAllNodesWithText(text)[0]

@Composable
fun <T> StateFlow<T>.collectAsStateWithLifecycleCompat(): State<T> = collectAsState()

/**
 * The label's own text layout: one line and nothing cut. Reading the layout result is the only way to tell a label
 * that fits from one drawn with an ellipsis, since both carry the same text in semantics.
 */
fun androidx.compose.ui.test.SemanticsNodeInteraction.assertSingleUnclippedLine() {
    val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
    fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult]
        .action?.invoke(results)
    org.junit.Assert.assertTrue("no text layout to measure for $this", results.isNotEmpty())
    val r = results.first()
    org.junit.Assert.assertEquals(
        "text wrapped onto more than one line: '${r.layoutInput.text}'",
        1,
        r.lineCount
    )
    org.junit.Assert.assertFalse("text was cut: '${r.layoutInput.text}'", r.hasVisualOverflow)
}
