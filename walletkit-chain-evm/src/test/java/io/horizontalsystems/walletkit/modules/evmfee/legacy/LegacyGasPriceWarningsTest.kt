package io.horizontalsystems.walletkit.modules.evmfee.legacy

import io.horizontalsystems.walletkit.modules.evmfee.FeeSettingsWarning
import org.junit.Assert.assertEquals
import org.junit.Test

class LegacyGasPriceWarningsTest {

    @Test
    fun stuckBound_usesExactDecimalMultiplierAtRoundingBoundary() {
        // 4_503_599_627_370_506 * 0.9 is 4_053_239_664_633_455.4 (rounds HALF_UP to ...455).
        // BigDecimal(0.9) drifts above 0.9 and would round to ...456, causing a false stuck warning.
        val recommended = 4_503_599_627_370_506L

        assertEquals(emptyList<FeeSettingsWarning>(), LegacyGasPriceService.warnings(4_053_239_664_633_455L, recommended))
        assertEquals(
            listOf(FeeSettingsWarning.RiskOfGettingStuckLegacy),
            LegacyGasPriceService.warnings(4_053_239_664_633_454L, recommended),
        )
    }

    @Test
    fun warnings_forOrdinaryPricesFlagStuckAndOverpricingBoundaries() {
        assertEquals(
            listOf(FeeSettingsWarning.RiskOfGettingStuckLegacy),
            LegacyGasPriceService.warnings(value = 89L, recommended = 100L),
        )
        assertEquals(
            emptyList<FeeSettingsWarning>(),
            LegacyGasPriceService.warnings(value = 90L, recommended = 100L),
        )
        assertEquals(
            emptyList<FeeSettingsWarning>(),
            LegacyGasPriceService.warnings(value = 149L, recommended = 100L),
        )
        assertEquals(
            listOf(FeeSettingsWarning.Overpricing),
            LegacyGasPriceService.warnings(value = 150L, recommended = 100L),
        )
    }
}
