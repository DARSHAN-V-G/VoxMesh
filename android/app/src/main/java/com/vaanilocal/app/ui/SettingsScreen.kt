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
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun SettingsScreen(
    endpointSilenceMs: Long,
    benchmarkMode: Boolean,
    onEndpointChange: (Long) -> Unit,
    onBenchmarkModeChange: (Boolean) -> Unit,
    onImportZip: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Settings & Benchmark", style = MaterialTheme.typography.headlineMedium)

        Column {
            Text("Clause Endpoint Silence: $endpointSilenceMs ms")
            Slider(
                value = endpointSilenceMs.toFloat(),
                onValueChange = { onEndpointChange(it.toLong()) },
                valueRange = 350f..900f
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Developer Benchmark Mode")
                Text(
                    "Writes per-utterance JSONL logs to filesDir/benchmarks/",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Switch(
                checked = benchmarkMode,
                onCheckedChange = onBenchmarkModeChange
            )
        }

        OutlinedButton(onClick = onImportZip, modifier = Modifier.fillMaxWidth()) {
            Text("Import Local Model Pack (.zip)")
        }

        Spacer(Modifier.weight(1f))
        Button(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
            Text("Back")
        }
    }
}
