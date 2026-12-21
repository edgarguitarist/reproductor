# Reproductor

Reproductor de audio y video para Android, al estilo MX Player, con lo que a MX le falta de fábrica:
**navegar una carpeta compartida de la red (SMB) y cargar solo el `.srt` que está junto al video**.

## Qué hace

- **Dos pestañas, como Cx y MX**: *Local* (las carpetas del teléfono con videos o audios, con cantidad y tamaño) y
  *Red* (los equipos guardados). Vista en lista o en cuadrícula, con miniaturas, duración y una barrita de lo visto.
  Arriba, "Seguir viendo" con lo último que se abrió (mantener pulsado para quitarlo).
- **Equipos de red (SMB2/3)**: Windows, NAS, Samba. Se guarda la IP o el nombre (admite `host:puerto`) y
  usuario/contraseña (`DOMINIO\usuario` también; vacío = invitado). Al abrirlo lista sus carpetas compartidas (con
  [dcerpc](https://github.com/rapid7/smbj-rpc)). Las miniaturas de red se sacan leyendo el video por SMB y quedan en
  caché.
- **Subtítulos automáticos**: al abrir `Peli.mkv` se cargan `Peli.srt`, `Peli.es.ass`, `Peli.en.vtt`… (SRT, ASS/SSA
  y VTT), en red y en el teléfono. La lista marca con "SRT", "ASS"… los videos que tienen. Se muestra el del idioma
  del teléfono; el botón CC cambia entre ellos. Los que vienen en Windows-1252 se pasan a UTF-8 (ñ y tildes bien).
- **Reproductor**: se pone en horizontal (o vertical si el video lo es), barra superior con título, aspecto, rotar y
  bloqueo. Gestos: deslizar a la derecha = volumen, a la izquierda = brillo, horizontal = avanzar/retroceder, doble
  toque a los lados = ±10 s, pellizcar = ajustar/llenar.
- **Ordenar** por nombre (natural: Cap 2 antes que Cap 10), fecha, tamaño o duración. Al abrir un archivo, siguiente y
  anterior recorren la carpeta en ese orden y solo con archivos del mismo tipo (video, audio o imagen).
- **Selección múltiple** (mantener pulsado): seleccionar todo / desmarcar, y en lote copiar, mover, eliminar (con
  confirmación y sus subtítulos), renombrar, compartir y marcar visto / no visto. Nunca sobrescribe.
- **Nuevo, a medias y visto**: insignia NUEVO en lo no abierto de los últimos 7 días, «23:10 de 1:42:00» con barra en
  lo empezado y ✓ VISTO en lo terminado; las carpetas resumen «3 nuevos · 2 a medias».
- **Carpetas favoritas** en Red: las carpetas donde más archivos se han abierto; mantener pulsada una la quita.
- **Panel Vista**: modos Carpetas / Todos los archivos / Carpetas › Subcarpetas, lista o cuadrícula, ordenar por título,
  fecha, tamaño, duración, tiempo reproducido, estado, tipo, ruta o resolución, y qué campos mostrar.
- **Cast a Chromecast / Google TV**: el teléfono sirve el archivo (también desde SMB) y los subtítulos en WebVTT;
  opción experimental de dejar el audio en el celular con ajuste de retraso.
- **SMB rápido**: varios bloques de 1 MiB pedidos por adelantado al leer, y escrituras en paralelo al copiar.
- **Copiar entre el teléfono y la PC** archivos o carpetas enteras (con subcarpetas; si la carpeta ya existe se completa
  sin sobrescribir), en las dos direcciones, en segundo plano con notificación (WorkManager). Escribe a
  `.parte` y renombra solo al terminar completo. Pestaña *Copias* con el avance y el historial.
- **Imágenes**: JPG, PNG, WebP y GIF animados, HEIC, AVIF… con zoom y deslizar entre ellas.
- **Ajustes** (idioma de subtítulos, salto del doble toque, mostrar imágenes, limpiar caché/historial/posiciones) y
  **Acerca de** (versión, datos técnicos, buscar actualización, librerías).
- Si la PC corta la conexión, la app se reconecta sola y reintenta una vez.
- **Retoma donde quedó** cada archivo y **se actualiza sola** desde los releases de este repo.
- También abre archivos sueltos, URLs http(s) y sirve de "Abrir con" para video y audio.

## Descargar

El APK está en los [releases](https://github.com/edgarguitarist/reproductor/releases/latest) de este repo, que es
también donde mira el actualizador de la app.

## Cómo está armado

| Archivo | Qué es |
|---|---|
| `Smb.kt` | Conexión SMB con [smbj](https://github.com/hierynomus/smbj), listado de carpetas y búsqueda de `.srt` hermanos. |
| `SmbDataSource.kt` | `DataSource` de Media3 para `smb://` (lecturas de 1 MiB) y el enrutador `Fuente` (smb o lo demás). |
| `Subtitulos.kt` | Lógica pura: qué `.srt` acompañan a un video, idioma de la etiqueta, conversión a UTF-8. Con pruebas. |
| `PlayerActivity.kt` | ExoPlayer + `PlayerView` a pantalla completa. |
| `MainActivity.kt` | Inicio y navegador de carpetas (Compose). |
| `Actualizador.kt` | Busca el último release de este repo, baja el APK, revisa la firma y abre el instalador. |

Decisiones que no se ven en el código a simple vista:

- smbj necesita MD4 para NTLM y el BouncyCastle de Android no lo trae: se usa `BCSecurityProvider` con el bcprov que
  trae smbj. R8 necesita las reglas de `proguard-rules.pro` (mbassador usa reflexión).
- Los subtítulos van por el camino *legacy* de Media3: con el parseo durante la extracción (el defecto en 1.5),
  saltar hacia adelante a mitad de un subtítulo lo deja sin mostrar hasta el siguiente.
- Media3 queda en 1.5.1 porque es la última que compila con `compileSdk 35`, el único SDK instalado.

## Compilar y probar

```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-22"; .\gradlew testDebugUnitTest assembleRelease
```

Para probar SMB sin tocar la PC: un Samba en Docker con el puerto 4445 y, en la app, `10.0.2.2:4445` desde el emulador.

```powershell
docker run -d --rm --name reproductor-smb -p 4445:445 -e USER=edgar -e PASS=prueba123 -e NAME=VIDEOS -v "C:\ruta\videos:/storage" dockurr/samba
```

## Pendiente (no hecho todavía)

- Descubrir equipos en la red (hoy hay que escribir la IP).
- Elegir un subtítulo a mano, y marcar los subtítulos que vienen dentro del MKV.
- Reproducción en segundo plano para audio.
