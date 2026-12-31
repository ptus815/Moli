package com.ljyh.mei.ui.screen.account

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.ljyh.mei.R
import com.ljyh.mei.data.network.NeteaseSessionType
import com.ljyh.mei.source.shared.OnlineSessionKind
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog

@Composable
internal fun rememberNeteaseSessionType(providerId: String? = null): NeteaseSessionType? = when (rememberSourceSessionState(providerId)?.kind) {
    OnlineSessionKind.None -> NeteaseSessionType.None
    OnlineSessionKind.Mobile -> NeteaseSessionType.Mobile
    OnlineSessionKind.Web, OnlineSessionKind.Other -> NeteaseSessionType.Web
    null -> null
}

@Composable
internal fun NeteaseLegacyWebSessionDialog(
    onDismiss: () -> Unit,
    onDoNotRemind: () -> Unit,
    onSignInAgain: () -> Unit,
    visible: Boolean = true,
) {
    GlasmioAlertDialog(
        visible = visible,
        onDismissRequest = onDismiss,
        title = stringResource(R.string.netease_web_session_notice_title),
        message = stringResource(R.string.netease_web_session_notice_message),
        buttons = listOf(
            GlasmioAlertButtonSpec(
                label = stringResource(R.string.netease_web_session_do_not_remind),
                role = GlasmioAlertButtonRole.Cancel,
                onClick = onDoNotRemind,
            ),
            GlasmioAlertButtonSpec(
                label = stringResource(R.string.netease_web_session_sign_in_again),
                onClick = onSignInAgain,
            ),
        ),
    )
}
