package com.ljyh.mei.ui.component

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ljyh.mei.BuildConfig
import com.ljyh.mei.R
import com.ljyh.mei.ui.component.utils.rememberAlertContent
import com.ljyh.mei.utils.AppUpdateDownloader
import com.ljyh.mei.utils.UpdateDownloadState
import com.ljyh.mei.utils.VersionUpdateResult
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog

@Composable
internal fun UpdateAlertDialog(
    visible: Boolean,
    title: String,
    message: String? = null,
    buttons: List<GlasmioAlertButtonSpec>,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    GlasmioAlertDialog(
        visible = visible,
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = title,
        message = message,
        buttons = buttons,
        content = content,
    )
}

@Composable
fun VersionUpdateAlert(
    result: VersionUpdateResult?,
    onDismiss: () -> Unit,
) {
    val visible = result != null
    val displayedResult = rememberAlertContent(result) ?: return
    val context = LocalContext.current
    val downloadState by AppUpdateDownloader.state.collectAsStateWithLifecycle()

    LaunchedEffect(visible) {
        if (!visible) AppUpdateDownloader.reset()
    }

    when (val update = displayedResult) {
        is VersionUpdateResult.UpdateAvailable -> {
            val canDownloadInApp = !update.requiresLogin && update.releaseUrl.endsWith(".apk", ignoreCase = true)
            val notes = remember(update.releaseNotes) {
                update.releaseNotes?.trim()?.takeIf { it.isNotEmpty() }?.let(::formatReleaseNotes)
            }

            if (downloadState is UpdateDownloadState.ReadyToInstall) {
                val apkFile = (downloadState as UpdateDownloadState.ReadyToInstall).file
                LaunchedEffect(apkFile) {
                    AppUpdateDownloader.installApk(context, apkFile)
                }
            }

            fun openInBrowser() {
                onDismiss()
                runCatching {
                    if (update.requiresLogin) {
                        Toast.makeText(
                            context,
                            R.string.about_beta_download_login_required,
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(update.releaseUrl))
                    context.startActivity(Intent.createChooser(intent, null))
                }
            }

            val buttons = when (val state = downloadState) {
                is UpdateDownloadState.Downloading -> listOf(
                    GlasmioAlertButtonSpec(
                        label = stringResource(R.string.cancel),
                        role = GlasmioAlertButtonRole.Cancel,
                        onClick = {
                            AppUpdateDownloader.cancel()
                            onDismiss()
                        },
                    ),
                )

                is UpdateDownloadState.ReadyToInstall -> listOf(
                    GlasmioAlertButtonSpec(
                        label = stringResource(R.string.cancel),
                        role = GlasmioAlertButtonRole.Cancel,
                        onClick = {
                            AppUpdateDownloader.reset()
                            onDismiss()
                        },
                    ),
                    GlasmioAlertButtonSpec(
                        label = stringResource(R.string.about_update_install),
                        onClick = { AppUpdateDownloader.installApk(context, state.file) },
                    ),
                )

                is UpdateDownloadState.Failed -> listOf(
                    GlasmioAlertButtonSpec(
                        label = stringResource(R.string.cancel),
                        role = GlasmioAlertButtonRole.Cancel,
                        onClick = {
                            AppUpdateDownloader.reset()
                            onDismiss()
                        },
                    ),
                    GlasmioAlertButtonSpec(
                        label = stringResource(R.string.about_update_open_browser),
                        onClick = {
                            AppUpdateDownloader.reset()
                            openInBrowser()
                        },
                    ),
                    GlasmioAlertButtonSpec(
                        label = stringResource(R.string.about_update_retry),
                        onClick = { AppUpdateDownloader.startDownload(context, update.releaseUrl, update.latestTag) },
                    ),
                )

                UpdateDownloadState.Idle -> listOf(
                    GlasmioAlertButtonSpec(
                        label = stringResource(R.string.cancel),
                        role = GlasmioAlertButtonRole.Cancel,
                        onClick = onDismiss,
                    ),
                    GlasmioAlertButtonSpec(
                        label = stringResource(
                            if (canDownloadInApp) R.string.about_update_download else R.string.about_open_update,
                        ),
                        onClick = {
                            if (canDownloadInApp) {
                                AppUpdateDownloader.startDownload(context, update.releaseUrl, update.latestTag)
                            } else {
                                openInBrowser()
                            }
                        },
                    ),
                )
            }

            UpdateAlertDialog(
                visible = visible,
                title = stringResource(
                    if (update.comparisonKnown) R.string.about_update_available_title
                    else R.string.about_beta_latest_build_title,
                ),
                message = stringResource(
                    if (update.comparisonKnown) R.string.about_update_available_message
                    else R.string.about_beta_comparison_unavailable_message,
                    update.latestTag,
                    update.currentBuildLabel ?: BuildConfig.VERSION_NAME,
                ),
                buttons = buttons,
                content = {
                    when (val state = downloadState) {
                        is UpdateDownloadState.Downloading -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val progressText = if (state.progress != null && state.totalBytes > 0) {
                                    "${formatMegabytes(state.downloadedBytes)} / ${formatMegabytes(state.totalBytes)} (${(state.progress * 100).toInt()}%)"
                                } else {
                                    stringResource(R.string.about_update_downloading)
                                }
                                Text(
                                    text = progressText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (state.progress != null) {
                                    LinearProgressIndicator(
                                        progress = { state.progress },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                } else {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                            }
                        }

                        is UpdateDownloadState.ReadyToInstall -> {
                            Text(
                                text = stringResource(R.string.about_update_ready),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }

                        is UpdateDownloadState.Failed -> {
                            Text(
                                text = stringResource(R.string.about_update_download_failed, state.message),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }

                        UpdateDownloadState.Idle -> {
                            if (notes != null) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp)
                                        .heightIn(max = 220.dp)
                                        .verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.about_update_changelog),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = notes,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                },
            )
        }

        VersionUpdateResult.UpToDate -> {
            UpdateAlertDialog(
                visible = visible,
                title = stringResource(R.string.about_update_up_to_date_title),
                message = stringResource(
                    R.string.about_update_up_to_date_message,
                    BuildConfig.VERSION_NAME,
                ),
                buttons = listOf(
                    GlasmioAlertButtonSpec(
                        label = stringResource(R.string.done),
                        role = GlasmioAlertButtonRole.Cancel,
                        onClick = onDismiss,
                    ),
                ),
            )
        }

        VersionUpdateResult.Failed -> {
            UpdateAlertDialog(
                visible = visible,
                title = stringResource(R.string.about_update_failed_title),
                message = stringResource(R.string.about_update_failed_message),
                buttons = listOf(
                    GlasmioAlertButtonSpec(
                        label = stringResource(R.string.done),
                        role = GlasmioAlertButtonRole.Cancel,
                        onClick = onDismiss,
                    ),
                ),
            )
        }
    }
}

private val HEADING_REGEX = Regex("^#{1,6}\\s*")
private val BULLET_REGEX = Regex("^[*+-]\\s+")
private val LINK_REGEX = Regex("\\[([^]]+)]\\([^)]+\\)")
private val MULTI_NEWLINE_REGEX = Regex("\\n{3,}")

private fun formatMegabytes(bytes: Long): String = "%.1f MB".format(bytes / (1024f * 1024f))

/** Light-weight markdown cleanup so release notes read well inside the alert card. */
private fun formatReleaseNotes(notes: String): String = notes.lineSequence()
    .map { raw ->
        val line = raw.trimStart()
        if (line.startsWith("<!--")) {
            ""
        } else {
            var text = HEADING_REGEX.replace(line, "")
            text = BULLET_REGEX.replace(text, "• ")
            text = LINK_REGEX.replace(text) { it.groupValues[1] }
            text.replace("**", "").replace("`", "").trimEnd()
        }
    }
    .joinToString("\n")
    .replace(MULTI_NEWLINE_REGEX, "\n\n")
    .trim()
