package com.vaanilocal.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vaanilocal.app.model.Role

@Composable
fun RoleSetupScreen(
    username: String,
    selectedRole: Role,
    modelStatus: String,
    isModelReady: Boolean,
    onUsernameChange: (String) -> Unit,
    onSelectRole: (Role) -> Unit,
    onImportZip: () -> Unit,
    onContinue: () -> Unit
) {
    var localName by remember(username) { mutableStateOf(username) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("VoxMesh", style = MaterialTheme.typography.headlineLarge)
        Text(
            "On-Device Encrypted EN ↔ HI Voice Translation",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(16.dp))

        OutlinedTextField(
            value = localName,
            onValueChange = {
                localName = it
                onUsernameChange(it)
            },
            label = { Text("Your Name / Phone Label") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(12.dp))

        Role.entries.forEach { role ->
            val isSelected = role == selectedRole
            Card(
                onClick = { onSelectRole(role) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    }
                )
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(role.displayName, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Loads ${role.code} ASR + ${role.srcLang.uppercase()}→${role.tgtLang.uppercase()} NMT + ${role.code} TTS",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Text("Model Pack Status: $modelStatus", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(12.dp))

        OutlinedButton(onClick = onImportZip, modifier = Modifier.fillMaxWidth()) {
            Text("Import Local Model Pack (.zip)")
        }
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = onContinue,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (isModelReady) "Continue to Call Lobby" else "Continue (WebRTC Test Mode)")
        }
    }
}
