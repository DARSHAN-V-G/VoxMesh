package com.vaanilocal.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import com.vaanilocal.app.model.Role

@Composable
fun CallLobbyScreen(
    role: Role,
    onCreateCall: () -> Unit,
    onJoinCall: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onBackToRole: () -> Unit
) {
    var roomCode by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("Call Lobby (${role.code})", style = MaterialTheme.typography.headlineMedium)
        Text(
            "On-device AI · Encrypted P2P WebRTC · Zero transcript relay",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(24.dp))

        Button(onClick = onCreateCall, modifier = Modifier.fillMaxWidth()) {
            Text("Create New Call Room")
        }

        Spacer(Modifier.height(20.dp))
        OutlinedTextField(
            value = roomCode,
            onValueChange = { roomCode = it.uppercase().trim() },
            label = { Text("Enter 8-char Room Code") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = { if (roomCode.isNotBlank()) onJoinCall(roomCode) },
            enabled = roomCode.length >= 4,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Join Call")
        }

        Spacer(Modifier.height(24.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TextButton(onClick = onBackToRole) { Text("Change Role") }
            TextButton(onClick = onOpenSettings) { Text("Settings & Benchmark") }
        }
    }
}
