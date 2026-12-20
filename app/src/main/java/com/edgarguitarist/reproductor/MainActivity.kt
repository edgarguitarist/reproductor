package com.edgarguitarist.reproductor

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { Inicio() } } }
    }
}

fun reproducir(ctx: Context, uri: Uri) = ctx.startActivity(
    Intent(ctx, PlayerActivity::class.java).setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
)

private fun legible(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.0f MB".format(bytes / (1L shl 20).toDouble())
    else -> "${bytes / 1024} KB"
}

@Composable
private fun Inicio() {
    val ctx = LocalContext.current
    var servidores by remember { mutableStateOf(Servidores.leer(ctx)) }
    var editando by remember { mutableStateOf<Servidor?>(null) }
    var nuevo by remember { mutableStateOf(false) }
    var pidiendoUrl by remember { mutableStateOf(false) }
    var abierto by remember { mutableStateOf<Servidor?>(null) }
    val elegir = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { u -> reproducir(ctx, u) } }

    abierto?.let { s -> Navegador(s) { abierto = null }; return }
    AvisoActualizacion()

    Column(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp)) {
        Text("Reproductor", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { elegir.launch(arrayOf("video/*", "audio/*")) }) { Text("Archivo") }
            OutlinedButton(onClick = { pidiendoUrl = true }) { Text("URL") }
            OutlinedButton(onClick = { nuevo = true }) { Text("+ Equipo de red") }
        }
        Spacer(Modifier.height(16.dp))
        if (servidores.isEmpty()) Text(
            "Agrega un equipo de la red (su IP o nombre) para navegar sus carpetas compartidas. Si junto al video hay un .srt con el mismo nombre, se carga solo.",
            style = MaterialTheme.typography.bodyMedium,
        )
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(servidores) { s ->
                Fila(s.titulo, if (s.usuario.isBlank()) "invitado" else s.usuario, onClick = { abierto = s }, onLongClick = { editando = s })
            }
        }
    }

    if (nuevo || editando != null) DialogoServidor(
        inicial = editando,
        onGuardar = { s ->
            servidores = servidores.filter { it != editando } + s
            Servidores.guardar(ctx, servidores); nuevo = false; editando = null
        },
        onBorrar = editando?.let { e -> { servidores = servidores - e; Servidores.guardar(ctx, servidores); editando = null } },
        onCerrar = { nuevo = false; editando = null },
    )
    if (pidiendoUrl) {
        var url by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pidiendoUrl = false },
            title = { Text("Abrir URL") },
            text = { OutlinedTextField(url, { url = it }, label = { Text("http://…") }, singleLine = true) },
            confirmButton = { TextButton(onClick = { pidiendoUrl = false; reproducir(ctx, Uri.parse(url.trim())) }, enabled = url.isNotBlank()) { Text("Abrir") } },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Fila(titulo: String, detalle: String?, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    Card(Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
        Column(Modifier.padding(14.dp)) {
            Text(titulo, maxLines = 2, overflow = TextOverflow.Ellipsis)
            detalle?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun Navegador(s: Servidor, onSalir: () -> Unit) {
    val ctx = LocalContext.current
    var share by remember { mutableStateOf(s.share) } // vacío = la lista de carpetas compartidas del equipo
    var ruta by remember { mutableStateOf("") }
    var entradas by remember { mutableStateOf<List<Entrada>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var intento by remember { mutableIntStateOf(0) }

    LaunchedEffect(share, ruta, intento) {
        entradas = null; error = null
        try {
            entradas = withContext(Dispatchers.IO) {
                if (share.isEmpty()) Smb.compartidas(ctx, s.host).map { Entrada(it, true, 0) }
                else Smb.listar(ctx, s.host, share, ruta).filter { it.carpeta || esMedia(it.nombre) }
            }
        } catch (e: Exception) {
            android.util.Log.w("Reproductor", "No se pudo listar ${s.titulo}\\$ruta", e)
            error = generateSequence(e as Throwable) { it.cause }.last().let { it.message ?: it.javaClass.simpleName }
        }
    }
    val subir = {
        when {
            ruta.isNotEmpty() -> ruta = ruta.substringBeforeLast('/', "")
            share.isNotEmpty() && s.share.isEmpty() -> share = ""
            else -> onSalir()
        }
    }
    BackHandler(onBack = subir)

    Column(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = subir) { Text("‹ Atrás") }
            Text(
                listOf("\\\\" + s.host, share, ruta.replace('/', '\\')).filter { it.isNotEmpty() }.joinToString("\\"),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(8.dp))
        val lista = entradas
        when {
            error != null -> Column {
                Text("No se pudo abrir: $error", color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { intento++ }) { Text("Reintentar") }
            }
            lista == null -> CircularProgressIndicator()
            lista.isEmpty() -> Text(if (share.isEmpty()) "El equipo no comparte ninguna carpeta." else "No hay carpetas ni archivos de audio o video.")
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(lista) { e ->
                    if (e.carpeta) Fila("📁 ${e.nombre}", null, onClick = {
                        if (share.isEmpty()) share = e.nombre else ruta = if (ruta.isEmpty()) e.nombre else "$ruta/${e.nombre}"
                    })
                    else Fila(e.nombre, legible(e.tamano), onClick = { reproducir(ctx, Smb.uri(s.host, share, "$ruta/${e.nombre}")) })
                }
            }
        }
    }
}

@Composable
private fun DialogoServidor(inicial: Servidor?, onGuardar: (Servidor) -> Unit, onBorrar: (() -> Unit)?, onCerrar: () -> Unit) {
    var host by remember { mutableStateOf(inicial?.host ?: "") }
    var share by remember { mutableStateOf(inicial?.share ?: "") }
    var usuario by remember { mutableStateOf(inicial?.usuario ?: "") }
    var clave by remember { mutableStateOf(inicial?.clave ?: "") }
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text(if (inicial == null) "Equipo de red" else "Editar equipo") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(host, { host = it.trim() }, label = { Text("PC o IP (192.168.1.10)") }, singleLine = true)
                OutlinedTextField(share, { share = it.trim().trim('\\', '/') }, label = { Text("Carpeta compartida (opcional)") }, singleLine = true)
                OutlinedTextField(usuario, { usuario = it }, label = { Text("Usuario (vacío = invitado)") }, singleLine = true)
                OutlinedTextField(
                    clave, { clave = it }, label = { Text("Contraseña") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onGuardar(Servidor(host, share, usuario.trim(), clave)) }, enabled = host.isNotBlank()) { Text("Guardar") }
        },
        dismissButton = { onBorrar?.let { TextButton(onClick = it) { Text("Borrar") } } },
    )
}
