# Respaldo nocturno a Google Drive

Cada noche GitHub copia los datos de la nube a la carpeta **SONOMIN respaldo** de su Drive (CSV, Excel, manifiesto de huellas SHA-256, fotos y audios nuevos). El tablero lo muestra en **Respaldo** (solo administrador).

## Instalación (una sola vez, 5 minutos)

1. Entre a https://script.google.com con la cuenta de Drive donde guardar → **Nuevo proyecto**.
2. Borre el código de ejemplo y pegue el contenido de `drive/respaldo_drive.gs`.
3. Cambie la línea `var TOKEN = '...'` por una clave larga inventada por usted (30+ caracteres). Anótela.
4. Menú **Ejecutar › autorizar** (función `autorizar`) y acepte los permisos de Drive.
5. **Implementar › Nueva implementación › Aplicación web** · Ejecutar como: **Yo** · Quién tiene acceso: **Cualquier persona**. Copie la URL que termina en `/exec`.
6. En GitHub (repositorio › Settings › Secrets and variables › Actions) cree dos secretos: `DRIVE_WEBHOOK_URL` (la URL) y `DRIVE_TOKEN` (la clave del paso 3). `SUPABASE_URL` y `SUPABASE_SERVICE_KEY` ya existen por el informe automático.
7. Pestaña **Actions › Respaldo SONOMIN a Google Drive › Run workflow** para el primer respaldo.

Sin la clave correcta el script de Drive no hace nada; solo toca la carpeta «SONOMIN respaldo».

## Qué queda en Drive

`datos/AAAA-MM-DD/` (mediciones.csv, SONOMIN_datos.xlsx, manifiesto.csv, resumen.json; se conservan 60 días), `fotos/<uuid>/…`, `audios/<uuid>/…` (solo se copian los nuevos).

## Integridad

`manifiesto.csv` compara la huella SHA-256 guardada por el celular con la recalculada: **OK**, **DIFIERE** (el dato cambió después de enviarse) o **SIN_HUELLA** (medición hecha con una app anterior a la 2.2).
