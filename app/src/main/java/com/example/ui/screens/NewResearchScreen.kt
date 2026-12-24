package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.AppInfo
import com.example.engine.UrlValidationResult
import com.example.engine.UrlValidator

/**
 * Espacio exclusivo para crear una investigación desde cero.
 * Nunca muestra la investigación anterior ni el resumen del archivo.
 */
@Composable
fun NewResearchScreen(
    onSaveAndExtract: (queryDescription: String, expectedResults: String, url: String) -> Unit,
    modifier: Modifier = Modifier
) {
    var queryDescription by rememberSaveable { mutableStateOf("") }
    var expectedResults by rememberSaveable { mutableStateOf("") }
    var urlInput by rememberSaveable { mutableStateOf("") }
    var queryError by remember { mutableStateOf<String?>(null) }

    val urlValidation = remember(urlInput) {
        if (urlInput.isBlank()) null else UrlValidator.validate(urlInput)
    }
    val urlError = (urlValidation as? UrlValidationResult.Invalid)?.reason
    val hasAnyInput = queryDescription.isNotBlank() || expectedResults.isNotBlank() || urlInput.isNotBlank()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Nueva investigación",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Comienza un trabajo desde cero. Define el tema, los resultados esperados y opcionalmente una URL HTTP o HTTPS.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (hasAnyInput) {
                TextButton(
                    onClick = {
                        queryDescription = ""
                        expectedResults = ""
                        urlInput = ""
                        queryError = null
                    },
                    modifier = Modifier.testTag("new_clear_form_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.RestartAlt,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Limpiar")
                }
            }
        }

        OutlinedTextField(
            value = queryDescription,
            onValueChange = {
                queryDescription = it
                if (queryError != null && it.isNotBlank()) queryError = null
            },
            label = { Text("¿Qué deseas investigar? *") },
            placeholder = { Text("Ejemplo: Cómo funcionan los bucles while en C++...") },
            isError = queryError != null,
            supportingText = queryError?.let { msg -> { Text(msg) } },
            minLines = 3,
            maxLines = 6,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("new_query_input")
        )

        OutlinedTextField(
            value = expectedResults,
            onValueChange = { expectedResults = it },
            label = { Text("¿Qué resultados esperas obtener? (opcional)") },
            placeholder = { Text("Ejemplo: Sintaxis, ejemplos de código, tablas comparativas...") },
            minLines = 2,
            maxLines = 5,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("new_expected_input")
        )

        OutlinedTextField(
            value = urlInput,
            onValueChange = { urlInput = it },
            label = { Text("URL de fuente (HTTP / HTTPS)") },
            placeholder = { Text("https://ejemplo.org/articulo") },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.Link,
                    contentDescription = null
                )
            },
            trailingIcon = if (urlInput.isNotEmpty()) {
                {
                    IconButton(onClick = { urlInput = "" }) {
                        Icon(
                            imageVector = Icons.Outlined.Clear,
                            contentDescription = "Limpiar URL"
                        )
                    }
                }
            } else {
                null
            },
            isError = urlError != null,
            supportingText = {
                when {
                    urlError != null -> Text(urlError)
                    urlInput.isNotBlank() && urlValidation is UrlValidationResult.Valid ->
                        Text("URL válida (${urlValidation.scheme.uppercase()} · ${urlValidation.host})")
                    else -> Text("Puedes dejarla vacía para guardar la investigación como borrador local.")
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("new_url_input")
        )

        Button(
            onClick = {
                if (queryDescription.isBlank()) {
                    queryError = "Este campo es obligatorio para guardar la investigación."
                    return@Button
                }
                if (urlError != null) return@Button
                onSaveAndExtract(queryDescription, expectedResults, urlInput)
            },
            enabled = urlError == null,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("save_research_button")
        ) {
            Icon(
                imageVector = if (urlInput.isNotBlank()) Icons.Outlined.TravelExplore else Icons.Outlined.Save,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                if (urlInput.isNotBlank()) "Iniciar extracción y guardar" else "Guardar borrador local"
            )
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = MaterialTheme.shapes.large,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Extracción disponible en v${AppInfo.PUBLIC_VERSION}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Analiza páginas HTML y texto plano conservando encabezados, listas, bloques de código, tablas y diagnóstico de limpieza (incluyendo páginas MediaWiki y documentación técnica). " +
                            "No elude autenticaciones ni ejecuta JavaScript completo. El soporte de PDF e imágenes con OCR está reservado para versiones futuras.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}
