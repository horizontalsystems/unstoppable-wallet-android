package io.horizontalsystems.walletkit.uiv3.components.tabs

data class TabItem<T>(
    val title: String,
    val selected: Boolean,
    val item: T,
)
