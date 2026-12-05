# Actualización automática de la app

GitHub compila y firma el APK y lo publica como *Release*. La app instalada pregunta a GitHub (al abrir y cada 6 horas), y si hay versión nueva ofrece descargarla, comprueba su SHA-256 y abre el instalador de Android. **Android siempre pide confirmar la instalación**: no puede ser silenciosa.

## Preparación (una sola vez)

1. Ejecute `PREPARAR_FIRMA.bat` (junto a las carpetas SONOMIN_android y SONOMIN_nube): copia al portapapeles la clave de firma de su Android Studio y abre la página de secretos de GitHub. Cree el secreto `KEYSTORE_B64` y pegue. Al usar **la misma clave** que ya firmó la app instalada, los celulares actualizan sin desinstalar y sin perder datos.
2. Ejecute `PUBLICAR_A_GITHUB.bat`: sube app, tablero, SQL y workflows. GitHub compila sola (Actions › «Compilar y publicar la app Android», 5–10 min).
3. Instale la primera versión 2.2.0 (descargue el APK del Release o instálela desde Android Studio). Desde ahí, cada versión nueva llega sola.

## Publicar una versión nueva

Suba `versionCode` (y `versionName`) en `android/app/build.gradle.kts`, edite `android/NOVEDADES.md` y ejecute `PUBLICAR_A_GITHUB.bat`. La etiqueta del Release es `app-<versionCode>`.

## Si la compilación falla

Abra Actions › la ejecución en rojo › el paso que falló. Pegue el mensaje y se corrige.
