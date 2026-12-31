package com.ljyh.mei.ui.component.utils

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/** Keeps an alert's last payload available while its controlled window fades out. */
@Composable
internal fun <T : Any> rememberAlertContent(value: T?): T? {
    var retained by remember { mutableStateOf(value) }
    SideEffect { if (value != null) retained = value }
    return value ?: retained
}
