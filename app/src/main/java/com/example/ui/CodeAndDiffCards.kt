package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Difference
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.CodeBlock
import com.example.model.DiffLine
import com.example.model.DiffLineType
import com.example.model.FileDiff
import com.example.ui.theme.CodeTextStyle
import com.example.ui.theme.LocalAntigravityColors
import kotlinx.coroutines.delay

@Composable
fun CodeBlockCard(
    codeBlock: CodeBlock,
    onApplyCode: (CodeBlock, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val extColors = LocalAntigravityColors.current
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    var showPathDialog by remember { mutableStateOf(false) }
    var targetPathInput by remember(codeBlock.id) {
        mutableStateOf(codeBlock.suggestedFilePath ?: defaultFileNameForLanguage(codeBlock.language))
    }

    val highlighted = remember(codeBlock.code, codeBlock.language) {
        SyntaxHighlighter.highlight(codeBlock.code, codeBlock.language, extColors)
    }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1800L)
            copied = false
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("code_block_card"),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, extColors.hairline)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Minimal hairline code header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Code,
                        contentDescription = null,
                        tint = extColors.textMuted,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = codeBlock.suggestedFilePath ?: codeBlock.language.lowercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    TextButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(codeBlock.code))
                            copied = true
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("copy_code_button")
                    ) {
                        Icon(
                            imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                            contentDescription = stringResource(R.string.cd_copy_code),
                            tint = if (copied) extColors.statusReady else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (copied) "Copied" else "Copy",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (copied) extColors.statusReady else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    TextButton(
                        onClick = { showPathDialog = true },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("apply_code_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FileOpen,
                            contentDescription = "Apply code snippet to workspace file",
                            tint = extColors.accent,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Apply",
                            style = MaterialTheme.typography.labelSmall,
                            color = extColors.accent
                        )
                    }
                }
            }

            HorizontalDivider(thickness = 1.dp, color = extColors.hairline)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .horizontalScroll(rememberScrollState())
                    .padding(14.dp)
            ) {
                Text(
                    text = highlighted,
                    style = CodeTextStyle
                )
            }
        }
    }

    if (showPathDialog) {
        AlertDialog(
            onDismissRequest = { showPathDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = {
                Text(
                    text = "Write to Workspace",
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter a relative path inside your SAF workspace folder:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = targetPathInput,
                        onValueChange = { targetPathInput = it },
                        singleLine = true,
                        label = { Text("Relative path") },
                        textStyle = CodeTextStyle,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("apply_code_path_input")
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPathDialog = false
                        if (targetPathInput.isNotBlank()) {
                            onApplyCode(codeBlock, targetPathInput.trim())
                        }
                    },
                    modifier = Modifier.testTag("confirm_apply_code_button")
                ) {
                    Text("Write File", color = extColors.accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showPathDialog = false }) {
                    Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }
}

@Composable
fun FileDiffCard(
    diff: FileDiff,
    onApplyDiff: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extColors = LocalAntigravityColors.current
    var expanded by remember(diff.id) { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("file_diff_card"),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (diff.isApplied) extColors.statusReady.copy(alpha = 0.45f) else extColors.hairline
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .heightIn(min = 48.dp)
                    .testTag("diff_expand_header"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Difference,
                        contentDescription = stringResource(R.string.cd_expand_diff),
                        tint = extColors.accent,
                        modifier = Modifier.size(16.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = diff.filePath,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "+${diff.additions}",
                                style = MaterialTheme.typography.labelSmall,
                                color = extColors.diffAddedText
                            )
                            Text(
                                text = "-${diff.deletions}",
                                style = MaterialTheme.typography.labelSmall,
                                color = extColors.diffRemovedText
                            )
                            if (diff.isApplied) {
                                Text(
                                    text = "Applied",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = extColors.statusReady
                                )
                            }
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilledTonalButton(
                        onClick = onApplyDiff,
                        enabled = !diff.isApplied,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (diff.isApplied) extColors.statusReadyBg else MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = if (diff.isApplied) extColors.statusReady else MaterialTheme.colorScheme.onSurface
                        ),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("apply_diff_button")
                    ) {
                        Text(
                            text = if (diff.isApplied) "Applied" else "Apply",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }

                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = stringResource(R.string.cd_expand_diff),
                        tint = extColors.textMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(),
                exit = shrinkVertically()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(thickness = 1.dp, color = extColors.hairline)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.background)
                            .horizontalScroll(rememberScrollState())
                            .padding(vertical = 8.dp)
                    ) {
                        diff.lines.forEach { line ->
                            DiffLineRow(line = line)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiffLineRow(line: DiffLine) {
    val extColors = LocalAntigravityColors.current
    val bgColor = when (line.type) {
        DiffLineType.ADDED -> extColors.diffAddedBg
        DiffLineType.REMOVED -> extColors.diffRemovedBg
        DiffLineType.HUNK_HEADER -> extColors.diffHunkBg
        DiffLineType.CONTEXT -> Color.Transparent
    }
    val textColor = when (line.type) {
        DiffLineType.ADDED -> extColors.diffAddedText
        DiffLineType.REMOVED -> extColors.diffRemovedText
        DiffLineType.HUNK_HEADER -> extColors.diffHunkText
        DiffLineType.CONTEXT -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val prefix = when (line.type) {
        DiffLineType.ADDED -> "+"
        DiffLineType.REMOVED -> "-"
        DiffLineType.HUNK_HEADER -> " "
        DiffLineType.CONTEXT -> " "
    }
    val lineNumLabel = when (line.type) {
        DiffLineType.HUNK_HEADER -> "···"
        DiffLineType.REMOVED -> (line.oldLineNumber?.toString() ?: "").padStart(3)
        DiffLineType.ADDED, DiffLineType.CONTEXT -> (line.newLineNumber?.toString() ?: "").padStart(3)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bgColor)
            .padding(horizontal = 12.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = lineNumLabel,
            style = CodeTextStyle,
            color = extColors.textMuted
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "$prefix ${line.content}",
            style = CodeTextStyle.copy(
                fontWeight = if (line.type == DiffLineType.HUNK_HEADER) FontWeight.SemiBold else FontWeight.Normal
            ),
            color = textColor
        )
    }
}

private fun defaultFileNameForLanguage(language: String): String = when (language.lowercase()) {
    "kotlin", "kt" -> "src/Main.kt"
    "python", "py" -> "main.py"
    "typescript", "ts" -> "src/index.ts"
    "javascript", "js" -> "src/index.js"
    "bash", "sh" -> "scripts/run.sh"
    "json" -> "config.json"
    "xml" -> "config.xml"
    else -> "snippet.txt"
}
