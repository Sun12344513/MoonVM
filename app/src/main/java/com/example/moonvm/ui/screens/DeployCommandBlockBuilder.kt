package com.example.moonvm.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.moonvm.localapi.DeployCommandBlock
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusRunning
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.TerminalBackground
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Generates sensible default multi-line command blocks for a given stack and exposure mode.
 */
fun defaultDeployBlocksFor(projectType: String, tunnelMode: String): List<DeployCommandBlock> {
    val list = mutableListOf<DeployCommandBlock>()
    when (projectType) {
        "NODE" -> {
            list += DeployCommandBlock(
                id = "blk_setup",
                title = "Install Node & Tools",
                script = "apt-get update -y && \\\n  DEBIAN_FRONTEND=noninteractive apt-get install -y git curl nodejs npm",
                kind = "SETUP"
            )
            list += DeployCommandBlock(
                id = "blk_build",
                title = "Install Dependencies",
                script = "npm install --no-audit --no-fund",
                kind = "BUILD"
            )
        }
        "PYTHON" -> {
            list += DeployCommandBlock(
                id = "blk_setup",
                title = "Install Python & Tools",
                script = "apt-get update -y && \\\n  DEBIAN_FRONTEND=noninteractive apt-get install -y git curl python3 python3-pip",
                kind = "SETUP"
            )
            list += DeployCommandBlock(
                id = "blk_build",
                title = "Install Requirements",
                script = "if [ -f requirements.txt ]; then\n  pip3 install --break-system-packages -r requirements.txt || pip3 install -r requirements.txt\nfi",
                kind = "BUILD"
            )
        }
        "DOCKER" -> {
            list += DeployCommandBlock(
                id = "blk_setup",
                title = "Prepare Docker Engine",
                script = "command -v docker >/dev/null 2>&1 || (\n  apt-get update -y && apt-get install -y git curl ca-certificates docker.io\n)\nservice docker start || true",
                kind = "SETUP"
            )
        }
        "DOCKER_COMPOSE" -> {
            list += DeployCommandBlock(
                id = "blk_setup",
                title = "Prepare Docker Compose",
                script = "command -v docker >/dev/null 2>&1 || (\n  apt-get update -y && apt-get install -y git curl ca-certificates docker.io docker-compose-v2\n)\nservice docker start || true",
                kind = "SETUP"
            )
        }
        else -> {
            list += DeployCommandBlock(
                id = "blk_setup",
                title = "Base Tools",
                script = "apt-get update -y && \\\n  DEBIAN_FRONTEND=noninteractive apt-get install -y git curl",
                kind = "SETUP"
            )
        }
    }
    if (tunnelMode == "TRY_CLOUDFLARE" || tunnelMode == "CLOUDFLARE_TOKEN") {
        list += DeployCommandBlock(
            id = "blk_tunnel_check",
            title = "Verify cloudflared",
            script = "command -v cloudflared >/dev/null 2>&1 || echo 'Note: install cloudflared or Docker for Cloudflare tunnel'",
            kind = "SETUP"
        )
    }
    return list
}

/**
 * Multi-line shell command editor where pressing Enter adds a continuation line with a `>` gutter
 * instead of re-numbering each line as a separate numbered step.
 */
@Composable
fun MultiLineShellEditor(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    minHeightDp: Int = 84
) {
    val lines = if (value.isEmpty()) listOf("") else value.split('\n')
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = TerminalBackground,
        border = BorderStroke(1.dp, GlassBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = minHeightDp.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Column(
                modifier = Modifier.padding(end = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                lines.forEachIndexed { idx, _ ->
                    Text(
                        text = if (idx == 0) "$" else ">",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold
                        ),
                        color = if (idx == 0) LuminousCyan else StatusWarning
                    )
                }
            }
            Box(modifier = Modifier.weight(1f)) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = TextMuted
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = { next -> onValueChange(next.replace("\r\n", "\n")) },
                    textStyle = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = JetBrainsMonoFamily,
                        color = TextPrimary
                    ),
                    cursorBrush = SolidColor(LuminousCyan),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
fun DeployCommandBlockBuilder(
    blocks: List<DeployCommandBlock>,
    onChange: (List<DeployCommandBlock>) -> Unit,
    onAutoFill: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Deploy Command Blocks",
                    style = MaterialTheme.typography.labelLarge,
                    color = LuminousCyan
                )
                Text(
                    "Enter adds a continuation line (>) inside the same block.",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
            TextButton(onClick = onAutoFill, modifier = Modifier.height(48.dp)) {
                Text("Auto Fill", color = StatusRunning)
            }
        }

        // Quick preset snippets
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val presets = listOf(
                "+ git/node" to ("Install Node.js" to "apt-get update -y && \\\n  DEBIAN_FRONTEND=noninteractive apt-get install -y git curl nodejs npm"),
                "+ python3" to ("Install Python 3" to "apt-get update -y && \\\n  DEBIAN_FRONTEND=noninteractive apt-get install -y git curl python3 python3-pip"),
                "+ docker" to ("Docker Build" to "docker build -t app:latest . && \\\n  docker run -d --rm -p \$PORT:\$PORT app:latest"),
                "+ cloudflared" to ("TryCloudflare" to "cloudflared tunnel --no-autoupdate \\\n  --url http://127.0.0.1:\$PORT")
            )
            presets.forEach { (chipLabel, pair) ->
                OutlinedButton(
                    onClick = {
                        val nextId = "blk_${System.currentTimeMillis() % 100000}_${blocks.size + 1}"
                        onChange(blocks + DeployCommandBlock(nextId, pair.first, pair.second, true, "CUSTOM"))
                    },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text(chipLabel, style = MaterialTheme.typography.labelSmall, color = LuminousCyan)
                }
            }
        }

        blocks.forEachIndexed { idx, block ->
            val badgeColor = when (block.kind) {
                "SETUP" -> LuminousCyan
                "BUILD" -> StatusWarning
                "RUN" -> StatusRunning
                "EXPOSE" -> ElectricBlue
                else -> TextSecondary
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF121A26),
                border = BorderStroke(1.dp, if (block.enabled) GlassBorder else Color.White.copy(alpha = 0.08f))
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .background(badgeColor.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(block.kind, style = MaterialTheme.typography.labelSmall, color = badgeColor)
                        }
                        OutlinedTextField(
                            value = block.title,
                            onValueChange = { newTitle ->
                                val copy = blocks.toMutableList()
                                copy[idx] = block.copy(title = newTitle)
                                onChange(copy)
                            },
                            placeholder = { Text("Block title", color = TextMuted) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = TerminalBackground,
                                unfocusedContainerColor = TerminalBackground,
                                focusedBorderColor = LuminousCyan,
                                unfocusedBorderColor = GlassBorder,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                                cursorColor = LuminousCyan
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = block.enabled,
                            onCheckedChange = { enabled ->
                                val copy = blocks.toMutableList()
                                copy[idx] = block.copy(enabled = enabled)
                                onChange(copy)
                            }
                        )
                    }

                    MultiLineShellEditor(
                        value = block.script,
                        onValueChange = { newScript ->
                            val copy = blocks.toMutableList()
                            copy[idx] = block.copy(script = newScript)
                            onChange(copy)
                        },
                        placeholder = "Type multi-line shell commands here...",
                        modifier = Modifier.testTag("deploy_block_editor_$idx")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            enabled = idx > 0,
                            onClick = {
                                val copy = blocks.toMutableList()
                                val item = copy.removeAt(idx)
                                copy.add(idx - 1, item)
                                onChange(copy)
                            }
                        ) {
                            Icon(
                                Icons.Outlined.ArrowUpward,
                                contentDescription = "Move block up",
                                tint = if (idx > 0) TextPrimary else TextMuted
                            )
                        }
                        IconButton(
                            enabled = idx < blocks.lastIndex,
                            onClick = {
                                val copy = blocks.toMutableList()
                                val item = copy.removeAt(idx)
                                copy.add(idx + 1, item)
                                onChange(copy)
                            }
                        ) {
                            Icon(
                                Icons.Outlined.ArrowDownward,
                                contentDescription = "Move block down",
                                tint = if (idx < blocks.lastIndex) TextPrimary else TextMuted
                            )
                        }
                        IconButton(
                            onClick = {
                                val copy = blocks.toMutableList()
                                copy.removeAt(idx)
                                onChange(copy)
                            }
                        ) {
                            Icon(
                                Icons.Outlined.DeleteOutline,
                                contentDescription = "Remove command block",
                                tint = StatusError
                            )
                        }
                    }
                }
            }
        }

        OutlinedButton(
            onClick = {
                val nextId = "blk_${System.currentTimeMillis() % 100000}_${blocks.size + 1}"
                onChange(blocks + DeployCommandBlock(nextId, "Deploy Command ${blocks.size + 1}", "", true, "CUSTOM"))
            },
            border = BorderStroke(1.dp, LuminousCyan.copy(alpha = 0.55f)),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("add_deploy_command_button")
        ) {
            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp), tint = LuminousCyan)
            Spacer(Modifier.width(6.dp))
            Text("Add Deploy Command", color = LuminousCyan, fontWeight = FontWeight.SemiBold)
        }
    }
}
