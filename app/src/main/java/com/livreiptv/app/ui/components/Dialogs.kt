package com.livreiptv.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun RenameDialog(
    title: String,
    currentName: String,
    originalName: String,
    onDismiss: () -> Unit,
    onConfirm: (String?) -> Unit
) {
    var text by remember(currentName) { mutableStateOf(currentName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Novo nome") }
                )
                if (currentName != originalName) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Original: $originalName",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(text.trim().ifEmpty { null }) }) {
                Text("Salvar")
            }
        }
    )
}

@Composable
fun GroupOptionsDialog(
    groupDisplayName: String,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onHide: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Grupo: $groupDisplayName") },
        text = {
            Column {
                Button(
                    onClick = onRename,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Renomear grupo")
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onHide,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Ocultar grupo inteiro")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Fechar")
            }
        }
    )
}

@Composable
fun ExportChoiceDialog(
    activeCount: Int,
    favoritesCount: Int,
    onDismiss: () -> Unit,
    onExportAllActive: () -> Unit,
    onExportFavorites: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Exportar lista .m3u") },
        text = {
            Column {
                Text(
                    text = "Escolha quais canais deseja incluir no arquivo .m3u limpo:",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = onExportAllActive,
                    enabled = activeCount > 0,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Todos os ativos ($activeCount)")
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onExportFavorites,
                    enabled = favoritesCount > 0,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Apenas favoritos ($favoritesCount)")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}
