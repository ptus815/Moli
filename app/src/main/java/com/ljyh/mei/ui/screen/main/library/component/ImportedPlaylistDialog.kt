package com.ljyh.mei.ui.screen.main.library.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.ljyh.mei.R
import com.ljyh.mei.data.model.room.Playlist
import com.ljyh.mei.ui.component.MeiloXProgressIndicator
import com.ljyh.mei.ui.screen.main.library.ImportedPlaylistViewModel
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import io.github.neoruaa.glasmio.ui.GlasmioAlertFieldGroup
import io.github.neoruaa.glasmio.ui.GlasmioAlertTextField

@Composable
fun ImportPlaylistDialog(
    visible: Boolean,
    viewModel: ImportedPlaylistViewModel,
    onDismiss: () -> Unit,
    onImported: (Playlist) -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsState()
    var linkText by remember { mutableStateOf(TextFieldValue()) }
    val focus = LocalFocusManager.current
    val colors = LocalGlassColors.current
    val inputValid = linkText.text.trim().isNotEmpty()

    LaunchedEffect(visible) {
        if (visible) {
            linkText = TextFieldValue()
            viewModel.clearError()
        }
    }

    fun submit() {
        if (!uiState.importing && inputValid) {
            focus.clearFocus()
            viewModel.importPlaylist(linkText.text) { playlist ->
                onDismiss()
                onImported(playlist)
            }
        }
    }

    GlasmioAlertDialog(
        visible = visible,
        onDismissRequest = { if (!uiState.importing) onDismiss() },
        title = stringResource(R.string.library_import_playlist_title),
        message = stringResource(R.string.library_import_playlist_subtitle),
        buttons = listOf(
            GlasmioAlertButtonSpec(
                label = stringResource(R.string.cancel),
                role = GlasmioAlertButtonRole.Cancel,
                enabled = !uiState.importing,
                onClick = onDismiss,
            ),
            GlasmioAlertButtonSpec(
                label = stringResource(
                    if (uiState.importing) R.string.library_import_playlist_importing
                    else R.string.library_import_playlist_confirm,
                ),
                enabled = !uiState.importing && inputValid,
                onClick = ::submit,
            ),
        ),
    ) {
        val placeholder = stringResource(R.string.library_import_playlist_placeholder)
        Column(Modifier.fillMaxWidth()) {
            GlasmioAlertFieldGroup {
                GlasmioAlertTextField(
                    value = linkText,
                    onValueChange = {
                        if (!uiState.importing && it.text.length <= 4096) {
                            linkText = it
                            if (uiState.error != null) viewModel.clearError()
                        }
                    },
                    placeholder = placeholder,
                    singleLine = true,
                    modifier = Modifier.semantics { contentDescription = placeholder },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done,
                        autoCorrectEnabled = false,
                    ),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                )
            }
            Spacer(Modifier.height(10.dp))
            if (uiState.importing) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MeiloXProgressIndicator(size = 16.dp)
                    Text(
                        text = stringResource(R.string.library_import_playlist_parsing_hint),
                        style = IosTypography.footnote,
                        color = colors.secondaryContent,
                    )
                }
            } else if (uiState.error != null) {
                Text(
                    text = uiState.error.orEmpty(),
                    style = IosTypography.footnote,
                    color = colors.destructive,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            } else {
                Text(
                    text = stringResource(R.string.library_import_playlist_platforms_hint),
                    style = IosTypography.footnote,
                    color = colors.secondaryContent,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
        }
    }
}
