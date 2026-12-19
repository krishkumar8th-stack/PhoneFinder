package com.krish.phonefinder

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
fun DevicesScreen(
    isDark: Boolean,
    onRemoteLocationReceived: (Double, Double) -> Unit,
    modifier: Modifier = Modifier
) {
    BleControls(
        isDark = isDark,
        onRemoteLocationReceived = onRemoteLocationReceived,
        modifier = modifier
    )
}

