package io.horizontalsystems.walletkit.modules.multiswap

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

class AmountFieldStateTest {

    private val reported = mutableListOf<BigDecimal?>()
    private val onAmountChange: (BigDecimal?) -> Unit = { reported.add(it) }

    @Test
    fun focus_putsCursorAtEnd() {
        val state = AmountFieldState(BigDecimal("22.24"))

        state.onFocusChanged(true)

        assertEquals(TextRange(5), state.textFieldValue.selection)
    }

    @Test
    fun cursorMoveOfFocusingTap_isOverridden() {
        val state = AmountFieldState(BigDecimal("22.24"))
        state.onFocusChanged(true)

        // The tap that focused the field lands inside the text and moves the cursor there
        state.onValueChange(TextFieldValue("22.24", TextRange(2)), onAmountChange)

        assertEquals(TextRange(5), state.textFieldValue.selection)
    }

    @Test
    fun laterCursorMove_isKept() {
        val state = AmountFieldState(BigDecimal("22.24"))
        state.onFocusChanged(true)
        state.onValueChange(TextFieldValue("22.24", TextRange(2)), onAmountChange)

        state.onValueChange(TextFieldValue("22.24", TextRange(1)), onAmountChange)

        assertEquals(TextRange(1), state.textFieldValue.selection)
    }

    @Test
    fun losingFocus_putsCursorAtStart() {
        val state = AmountFieldState(BigDecimal("22.24"))
        state.onFocusChanged(true)

        state.onFocusChanged(false)

        assertEquals(TextRange.Zero, state.textFieldValue.selection)
    }

    @Test
    fun typedDigit_isReported() {
        val state = AmountFieldState(BigDecimal("22.24"))
        state.onFocusChanged(true)

        state.onValueChange(TextFieldValue("22.241", TextRange(6)), onAmountChange)

        assertEquals("22.241", state.textFieldValue.text)
        assertEquals(listOf<BigDecimal?>(BigDecimal("22.241")), reported)
    }

    @Test
    fun textThatIsNotANumber_isRefused() {
        val state = AmountFieldState(BigDecimal("1.5"))

        state.onValueChange(TextFieldValue("1.5.", TextRange(4)), onAmountChange)

        assertEquals("1.5", state.textFieldValue.text)
        assertEquals(emptyList<BigDecimal?>(), reported)
    }

    @Test
    fun clearedText_reportsNoAmount() {
        val state = AmountFieldState(BigDecimal("1.5"))

        state.onValueChange(TextFieldValue(""), onAmountChange)

        assertEquals(listOf<BigDecimal?>(null), reported)
    }

    @Test
    fun sync_keepsTextThatEqualsTheAmount() {
        val state = AmountFieldState(null)
        state.onValueChange(TextFieldValue("5.", TextRange(2)), onAmountChange)

        state.sync(BigDecimal("5"))

        assertEquals("5.", state.textFieldValue.text)
    }

    @Test
    fun sync_replacesTextForAnotherAmount() {
        val state = AmountFieldState(BigDecimal("5"))

        state.sync(BigDecimal("7.25"))
        assertEquals("7.25", state.textFieldValue.text)

        state.sync(null)
        assertEquals("", state.textFieldValue.text)
    }

    @Test
    fun sync_whileFocused_putsCursorAtEnd() {
        val state = AmountFieldState(BigDecimal("14.31"))
        state.onFocusChanged(true)

        state.sync(BigDecimal("22.24"))

        assertEquals(TextRange(5), state.textFieldValue.selection)
    }
}
