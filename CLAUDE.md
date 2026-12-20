# Reproductor

App Android (Kotlin + Compose + Media3) para reproducir audio y video por SMB con subtítulos `.srt` automáticos.
Qué hace y cómo está armada: `README.md`.

- Compilar: `JAVA_HOME="/c/Program Files/Java/jdk-22" ./gradlew testDebugUnitTest assembleRelease`.
- Probar siempre el APK de **release** en el emulador (AVD `afinador`, sin ventana) contra un Samba en Docker
  (`dockurr/samba`, puerto 4445 → `10.0.2.2:4445`): R8 puede romper smbj y las pruebas unitarias no lo ven.
- Para los saltos usar los botones ±5/+15 del reproductor: tocar la barra de progreso por adb no es fiable.

## Publicar una versión

El código va a `edgarguitarist/reproductor` (privado); el APK, a `edgarguitarist/reproductor-releases` (público),
que es de donde lee el actualizador de la app. `gh` con la cuenta `edgarguitarist`.

1. Subir `versionCode` y `versionName` en `app/build.gradle.kts`.
2. `./gradlew testDebugUnitTest assembleRelease` y comprobar que la firma es la de Lince
   (`apksigner verify --print-certs`, `CN=Lince`): con otra llave Android no deja actualizar encima.
3. Probar el APK de release en el emulador (ver arriba).
4. Commit en `master` con el formato `Reproductor X.Y.Z: qué cambió` y `git push`.
5. `cp app/build/outputs/apk/release/app-release.apk dist/Reproductor-X.Y.Z.apk` y
   `gh release create vX.Y.Z dist/Reproductor-X.Y.Z.apk -R edgarguitarist/reproductor-releases --title "Reproductor X.Y.Z" --notes "qué cambió"`.
   El actualizador toma el primer `.apk` del release más reciente.
