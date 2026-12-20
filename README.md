# Reproductor

Reproductor de audio y video para Android, al estilo MX Player, con lo que a MX le falta de fábrica:
**navegar una carpeta compartida de la red (SMB) y cargar solo el `.srt` que está junto al video**.

## Qué hace

- **Carpetas de red (SMB2/3)**: Windows, NAS, Samba. Se guarda `PC o IP` (admite `host:puerto`), la carpeta
  compartida, y usuario/contraseña (`DOMINIO\usuario` también; vacío = invitado). Mantener pulsada una carpeta para
  editarla o borrarla.
- **Subtítulos automáticos**: al abrir `Peli.mkv` se cargan `Peli.srt`, `Peli.es.srt`, `Peli.en.forced.srt`…
  Se muestra el del idioma del teléfono (o el que no tiene etiqueta); el botón CC cambia entre ellos.
  Los `.srt` en Windows-1252 (lo normal en español) se convierten a UTF-8 para que salgan bien la ñ y las tildes.
- **Retoma donde quedó** cada archivo (salvo que faltaran menos de 10 s).
- También abre archivos del teléfono, URLs http(s) y sirve de "Abrir con" para video y audio.
- **Se actualiza sola**: al abrir, si hay un release nuevo pregunta, baja el APK y abre el instalador (el mismo
  esquema que Clima y Lince).

## Descargar

El código es privado; los APK están en el repo público
[reproductor-releases](https://github.com/edgarguitarist/reproductor-releases/releases/latest), que es donde mira
el actualizador de la app (un repo privado no se puede leer desde el teléfono sin meter un token en el APK).

## Cómo está armado

| Archivo | Qué es |
|---|---|
| `Smb.kt` | Conexión SMB con [smbj](https://github.com/hierynomus/smbj), listado de carpetas y búsqueda de `.srt` hermanos. |
| `SmbDataSource.kt` | `DataSource` de Media3 para `smb://` (lecturas de 1 MiB) y el enrutador `Fuente` (smb o lo demás). |
| `Subtitulos.kt` | Lógica pura: qué `.srt` acompañan a un video, idioma de la etiqueta, conversión a UTF-8. Con pruebas. |
| `PlayerActivity.kt` | ExoPlayer + `PlayerView` a pantalla completa. |
| `MainActivity.kt` | Inicio y navegador de carpetas (Compose). |
| `Actualizador.kt` | Busca el último release en `reproductor-releases`, baja el APK, revisa la firma y abre el instalador. |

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

- Gestos tipo MX: deslizar para brillo, volumen y avance; bloqueo de pantalla.
- Listar las carpetas compartidas de un equipo (hoy hay que escribir el nombre) y descubrir equipos en la red.
- Subtítulos `.ass`/`.vtt` junto al video, y elegir un `.srt` a mano.
- Reproducción en segundo plano para audio.
