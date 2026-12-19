package com.krish.phonefinder

import androidx.compose.runtime.Composable

@Composable
fun DevicesScreen(
    isDark: Boolean,
    onRemoteLocationReceived: (Double, Double) -> Unit
) {
    BleControls(
        isDark = isDark,
        onRemoteLocationReceived = onRemoteLocationReceived
    )
}

