package eu.kanade.presentation.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.data.translation.ToriiTranslationOptions
import eu.kanade.tachiyomi.ui.reader.TranslationProgress
import eu.kanade.tachiyomi.ui.reader.TranslationScope
import eu.kanade.tachiyomi.ui.reader.TranslationSummary
import eu.kanade.tachiyomi.ui.reader.formatCredits
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.roundedfilled.Visibility
import mihon.icons.materialsymbols.roundedfilled.VisibilityOff
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun TranslationProgressDialog(
    progress: TranslationProgress,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(MR.strings.translation_in_progress_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)) {
                val statusText = when (val scope = progress.scope) {
                    is TranslationScope.SinglePage -> stringResource(
                        MR.strings.translation_page_progress,
                        scope.pageNumber,
                    )
                    is TranslationScope.Chapter -> stringResource(
                        MR.strings.translation_chapter_progress,
                        progress.currentPageNumber,
                        progress.totalPages,
                    )
                }

                val fraction = progress.fraction
                if (fraction != null) {
                    Text(statusText)
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator()
                        Text(statusText)
                    }
                }

                progress.creditsUsedSoFar?.let { used ->
                    Text(
                        text = stringResource(MR.strings.translation_credits_used_so_far, formatCredits(used)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text(stringResource(MR.strings.action_cancel))
            }
        },
    )
}

@Composable
fun TranslationResultDialog(
    summary: TranslationSummary,
    onDismissRequest: () -> Unit,
) {
    val titleRes = when {
        summary.cancelled -> MR.strings.translation_cancelled_title
        summary.translatedPages == 0 && summary.skippedCachedPages == 0 && summary.errorMessage != null ->
            MR.strings.translation_failed_title
        summary.failedPages > 0 -> MR.strings.translation_finished_with_errors_title
        else -> MR.strings.translation_finished_title
    }

    val scopeText = when (val scope = summary.scope) {
        is TranslationScope.SinglePage -> stringResource(MR.strings.translation_scope_single_page, scope.pageNumber)
        is TranslationScope.Chapter -> stringResource(
            MR.strings.translation_scope_chapter,
            summary.translatedPages,
            scope.totalPages,
        )
    }

    val creditsUsedText = summary.creditsUsed?.let(::formatCredits)
        ?: stringResource(MR.strings.translation_detail_credits_unknown)
    val languageLabel = remember(summary.targetLang) {
        ToriiTranslationOptions.LANGUAGES.firstOrNull { it.first == summary.targetLang }?.second ?: summary.targetLang
    }
    val modelLabel = remember(summary.model) {
        ToriiTranslationOptions.MODELS.firstOrNull { it.first == summary.model }?.second ?: summary.model
    }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(stringResource(titleRes)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            ) {
                TranslationDetailRow(
                    label = stringResource(MR.strings.translation_detail_scope),
                    value = scopeText,
                )
                if (summary.skippedCachedPages > 0) {
                    Text(
                        text = stringResource(MR.strings.translation_detail_skipped_cached, summary.skippedCachedPages),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (summary.failedPages > 0) {
                    Text(
                        text = stringResource(MR.strings.translation_detail_failed_pages, summary.failedPages),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                HorizontalDivider()

                TranslationDetailRow(
                    label = stringResource(MR.strings.translation_detail_credits_used),
                    value = creditsUsedText,
                    emphasize = true,
                )
                summary.stackSurcharge?.takeIf { it > 0.0 }?.let { surcharge ->
                    TranslationDetailRow(
                        label = stringResource(MR.strings.translation_detail_stack_surcharge),
                        value = formatCredits(surcharge),
                    )
                }
                summary.creditsRemaining?.let { remaining ->
                    TranslationDetailRow(
                        label = stringResource(MR.strings.translation_detail_credits_remaining),
                        value = formatCredits(remaining),
                    )
                }

                HorizontalDivider()

                TranslationDetailRow(
                    label = stringResource(MR.strings.translation_detail_language),
                    value = languageLabel,
                )
                TranslationDetailRow(
                    label = stringResource(MR.strings.translation_detail_model),
                    value = modelLabel,
                )

                summary.errorMessage?.let { error ->
                    HorizontalDivider()
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismissRequest) {
                Text(stringResource(MR.strings.action_ok))
            }
        },
    )
}

@Composable
private fun TranslationDetailRow(
    label: String,
    value: String,
    emphasize: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (emphasize) FontWeight.SemiBold else FontWeight.Normal,
            color = if (emphasize) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
fun TranslationSettingsDialog(
    initialApiKey: String,
    initialTargetLang: String,
    initialModel: String,
    initialFont: String,
    initialTextAlign: String,
    onSave: (apiKey: String, targetLang: String, model: String, font: String, textAlign: String) -> Unit,
    onDismissRequest: () -> Unit,
) {
    var apiKey by rememberSaveable { mutableStateOf(initialApiKey) }
    var showApiKey by rememberSaveable { mutableStateOf(false) }
    var targetLang by rememberSaveable { mutableStateOf(initialTargetLang) }
    var model by rememberSaveable { mutableStateOf(initialModel) }
    var font by rememberSaveable { mutableStateOf(initialFont) }
    var textAlign by rememberSaveable { mutableStateOf(initialTextAlign) }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(stringResource(MR.strings.pref_category_ai_translation)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            ) {
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text(stringResource(MR.strings.pref_translation_api_key)) },
                    placeholder = { Text(stringResource(MR.strings.translation_api_key_hint)) },
                    supportingText = { Text(stringResource(MR.strings.translation_api_key_helper)) },
                    singleLine = true,
                    visualTransformation = if (showApiKey) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        IconButton(onClick = { showApiKey = !showApiKey }) {
                            Icon(
                                imageVector = if (showApiKey) {
                                    MaterialSymbols.RoundedFilled.VisibilityOff
                                } else {
                                    MaterialSymbols.RoundedFilled.Visibility
                                },
                                contentDescription = null,
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                OptionChipGroup(
                    label = stringResource(MR.strings.pref_translation_target_language),
                    options = ToriiTranslationOptions.LANGUAGES,
                    selectedKey = targetLang,
                    onSelect = { targetLang = it },
                )

                OptionChipGroup(
                    label = stringResource(MR.strings.pref_translation_model),
                    options = ToriiTranslationOptions.MODELS,
                    selectedKey = model,
                    onSelect = { model = it },
                )

                OptionChipGroup(
                    label = stringResource(MR.strings.pref_translation_font),
                    options = ToriiTranslationOptions.FONTS,
                    selectedKey = font,
                    onSelect = { font = it },
                )

                OptionChipGroup(
                    label = stringResource(MR.strings.pref_translation_text_align),
                    options = ToriiTranslationOptions.TEXT_ALIGNS,
                    selectedKey = textAlign,
                    onSelect = { textAlign = it },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(apiKey, targetLang, model, font, textAlign) },
            ) {
                Text(stringResource(MR.strings.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text(stringResource(MR.strings.action_cancel))
            }
        },
    )
}

@Composable
private fun OptionChipGroup(
    label: String,
    options: List<Pair<String, String>>,
    selectedKey: String,
    onSelect: (String) -> Unit,
) {
    Column(modifier = Modifier.padding(top = MaterialTheme.padding.extraSmall)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        ) {
            options.forEach { (key, title) ->
                FilterChip(
                    selected = selectedKey == key,
                    onClick = { onSelect(key) },
                    label = { Text(title) },
                )
            }
        }
    }
}
