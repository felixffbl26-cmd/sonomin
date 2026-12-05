/**
 * SONOMIN · Receptor del respaldo nocturno en Google Drive.
 *
 * Se pega UNA vez en https://script.google.com (proyecto nuevo) con la cuenta de Drive donde se quiere guardar.
 * Luego: Implementar > Nueva implementación > Aplicación web > Ejecutar como: Yo > Quién tiene acceso: Cualquier persona.
 * La URL que termina en /exec y el TOKEN de abajo se guardan como secretos en GitHub (DRIVE_WEBHOOK_URL y DRIVE_TOKEN).
 *
 * Seguridad: sin el TOKEN correcto el script no hace nada. Solo crea y lee archivos dentro de la carpeta
 * "SONOMIN respaldo" de su Drive; no toca ningún otro archivo.
 */

// 1) Invente una clave larga (30 o más caracteres) y péguela aquí y en el secreto DRIVE_TOKEN de GitHub.
var TOKEN = 'CAMBIE-ESTA-CLAVE-POR-UNA-LARGA-Y-SECRETA';
var CARPETA_RAIZ = 'SONOMIN respaldo';

function doGet(e) {
  return salida({ ok: true, mensaje: 'SONOMIN receptor activo. Use POST con token.' });
}

function doPost(e) {
  try {
    var p = JSON.parse(e.postData.contents);
    if (!p.token || p.token !== TOKEN) return salida({ ok: false, error: 'token' });
    var raiz = carpetaRaiz();
    if (p.accion === 'ping') {
      return salida({ ok: true, carpeta: raiz.getUrl(), usado: archivosTotales(raiz) });
    }
    if (p.accion === 'listar') {
      // devuelve las rutas ya guardadas dentro de una carpeta ("fotos" o "audios"), para no repetir
      var base = subcarpeta(raiz, p.carpeta);
      return salida({ ok: true, rutas: listarRutas(base, '') });
    }
    if (p.accion === 'guardar') {
      var partes = String(p.ruta).split('/').filter(function (x) { return x; });
      if (!partes.length || partes.some(function (x) { return x === '..'; })) return salida({ ok: false, error: 'ruta' });
      var nombre = partes.pop();
      var dir = raiz;
      partes.forEach(function (n) { dir = subcarpeta(dir, n); });
      var bytes = Utilities.base64Decode(p.base64);
      var blob = Utilities.newBlob(bytes, p.mime || 'application/octet-stream', nombre);
      var viejos = dir.getFilesByName(nombre);
      while (viejos.hasNext()) viejos.next().setTrashed(true);     // el mismo nombre se reemplaza
      var f = dir.createFile(blob);
      return salida({ ok: true, id: f.getId(), bytes: bytes.length });
    }
    if (p.accion === 'limpiar') {
      // conserva solo los ultimos N respaldos diarios de datos (carpeta datos/AAAA-MM-DD)
      var datos = subcarpeta(raiz, 'datos');
      var nombres = [];
      var it = datos.getFolders();
      while (it.hasNext()) nombres.push(it.next().getName());
      nombres.sort();
      var quitar = nombres.slice(0, Math.max(0, nombres.length - (p.conservar || 60)));
      quitar.forEach(function (n) { var i = datos.getFoldersByName(n); while (i.hasNext()) i.next().setTrashed(true); });
      return salida({ ok: true, eliminadas: quitar.length });
    }
    return salida({ ok: false, error: 'accion' });
  } catch (err) {
    return salida({ ok: false, error: String(err) });
  }
}

function salida(o) {
  return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON);
}

function carpetaRaiz() {
  var it = DriveApp.getRootFolder().getFoldersByName(CARPETA_RAIZ);
  return it.hasNext() ? it.next() : DriveApp.getRootFolder().createFolder(CARPETA_RAIZ);
}

function subcarpeta(padre, nombre) {
  var it = padre.getFoldersByName(nombre);
  return it.hasNext() ? it.next() : padre.createFolder(nombre);
}

function listarRutas(carpeta, prefijo) {
  var salidaRutas = [];
  var f = carpeta.getFiles();
  while (f.hasNext()) salidaRutas.push(prefijo + f.next().getName());
  var d = carpeta.getFolders();
  while (d.hasNext()) {
    var sub = d.next();
    salidaRutas = salidaRutas.concat(listarRutas(sub, prefijo + sub.getName() + '/'));
  }
  return salidaRutas;
}

function archivosTotales(carpeta) {
  var n = 0, f = carpeta.getFiles();
  while (f.hasNext()) { f.next(); n++; }
  var d = carpeta.getFolders();
  while (d.hasNext()) n += archivosTotales(d.next());
  return n;
}

/** Ejecute esta función una vez desde el editor para autorizar los permisos de Drive. */
function autorizar() {
  carpetaRaiz();
}
