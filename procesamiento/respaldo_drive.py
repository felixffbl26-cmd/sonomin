#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
SONOMIN - Respaldo nocturno de la nube (Supabase) en Google Drive.

Cada noche (GitHub Actions) copia a la carpeta "SONOMIN respaldo" de su Drive:
  datos/AAAA-MM-DD/mediciones.csv      todas las mediciones (incluidas las de la papelera)
  datos/AAAA-MM-DD/SONOMIN_datos.xlsx  mediciones, posiciones, eventos, alertas, auditoria, informes
  datos/AAAA-MM-DD/manifiesto.csv      huella SHA-256 de cada medicion, recalculada y comparada
  fotos/<uuid>/...jpg   audios/<uuid>/...wav   solo los archivos nuevos (los ya copiados se omiten)
y anota el resultado en la tabla `respaldos` para verlo en el tablero (vista "Respaldo").

Variables de entorno (secretos del repositorio, nunca en el codigo):
  SUPABASE_URL, SUPABASE_SERVICE_KEY   igual que el informe automatico
  DRIVE_WEBHOOK_URL, DRIVE_TOKEN       direccion /exec del Apps Script y su clave
Uso:
  python procesamiento/respaldo_drive.py                 # respaldo completo a Drive
  python procesamiento/respaldo_drive.py --local salida  # sin Drive: deja todo en la carpeta "salida"
  python procesamiento/respaldo_drive.py --sin-archivos  # solo datos (sin fotos ni audios)
"""
import argparse
import base64
import csv
import hashlib
import io
import json
import math
import os
import sys
import time
from datetime import datetime, timedelta, timezone
from urllib.parse import quote

import requests

LIMA = timezone(timedelta(hours=-5))
PAGINA = 1000
SEP = "\x1f"
MAX_ARCHIVO = 18 * 1024 * 1024          # el receptor de Drive acepta cuerpos de hasta ~25 MB en base64
TABLAS = ["mediciones", "posiciones", "eventos", "alertas", "alertas_lecturas", "auditoria", "informes", "proyectos_meta"]


def salir(msg):
    print("ERROR: " + msg, file=sys.stderr)
    sys.exit(1)


def cab(clave, extra=None):
    h = {"apikey": clave, "Authorization": "Bearer " + clave}
    if extra:
        h.update(extra)
    return h


# --------------------------------------------------------------------------- huella de integridad
def _c2(v):
    return int(math.floor(float(v or 0) * 100.0 + 0.5))


def cadena_huella(m):
    """Debe coincidir con Huella.cadena() de la app (Espectro.kt)."""
    return SEP.join([
        "v1", str(m.get("uuid") or ""), str(int(m.get("inicio_ms") or 0)),
        str(int(math.floor(float(m.get("duracion_s") or 0) * 1000.0 + 0.5))),
        m.get("proyecto") or "", m.get("punto") or "",
        str(_c2(m.get("leq_dba"))), str(_c2(m.get("lmax_dba"))), str(_c2(m.get("lmin_dba"))),
        str(_c2(m.get("l10_dba"))), str(_c2(m.get("l50_dba"))), str(_c2(m.get("l90_dba"))),
        str(_c2(m.get("offset_cal_db"))), "1" if m.get("calibrado") else "0",
        m.get("serie_1s") or "", m.get("espectro_tercios") or "", m.get("evaluador") or "",
    ])


def huella(m):
    return hashlib.sha256(cadena_huella(m).encode("utf-8")).hexdigest()


def estado_huella(m):
    guardada = (m.get("huella_sha256") or "").strip().lower()
    if not guardada:
        return "SIN_HUELLA", ""
    calc = huella(m)
    return ("OK" if calc == guardada else "DIFIERE"), calc


# --------------------------------------------------------------------------- lectura de Supabase
def leer_tabla(url, clave, tabla, orden=None):
    filas, desde = [], 0
    while True:
        params = {"select": "*", "limit": PAGINA, "offset": desde}
        if orden:
            params["order"] = orden
        r = requests.get(f"{url}/rest/v1/{tabla}", headers=cab(clave), params=params, timeout=60)
        if r.status_code in (400, 404):
            print(f"  (tabla {tabla} no disponible: se omite)")
            return []
        if r.status_code >= 300:
            salir(f"leer {tabla}: HTTP {r.status_code} {r.text[:200]}")
        bloque = r.json()
        filas.extend(bloque)
        if len(bloque) < PAGINA:
            return filas
        desde += PAGINA


def descargar_objeto(url, clave, bucket, ruta):
    destino = f"{url}/storage/v1/object/{bucket}/" + "/".join(quote(p) for p in ruta.split("/"))
    r = requests.get(destino, headers=cab(clave), timeout=120)
    if r.status_code >= 300:
        return None
    return r.content


# --------------------------------------------------------------------------- destino: Drive o carpeta local
class Drive:
    def __init__(self, url, token):
        self.url, self.token = url, token

    def _post(self, cuerpo, espera=180):
        cuerpo = dict(cuerpo, token=self.token)
        ultimo = ""
        for intento in range(3):
            try:
                r = requests.post(self.url, data=json.dumps(cuerpo), headers={"Content-Type": "text/plain;charset=utf-8"},
                                  timeout=espera, allow_redirects=True)
                j = r.json()
                if j.get("ok"):
                    return j
                ultimo = str(j.get("error") or j)
                if ultimo == "token":
                    salir("El receptor de Drive rechazo la clave (DRIVE_TOKEN no coincide con el del Apps Script).")
            except ValueError:
                ultimo = f"respuesta no valida (HTTP {r.status_code}); revise que la implementacion sea 'Cualquier persona'"
            except requests.RequestException as e:
                ultimo = str(e)
            time.sleep(3 * (intento + 1))
        raise RuntimeError(ultimo)

    def ping(self):
        return self._post({"accion": "ping"}, 60)

    def listar(self, carpeta):
        return set(self._post({"accion": "listar", "carpeta": carpeta}, 120).get("rutas", []))

    def guardar(self, ruta, datos, mime):
        self._post({"accion": "guardar", "ruta": ruta, "mime": mime, "base64": base64.b64encode(datos).decode("ascii")})

    def limpiar(self, conservar=60):
        try:
            self._post({"accion": "limpiar", "conservar": conservar}, 60)
        except Exception:
            pass


class Local:
    def __init__(self, carpeta):
        self.base = carpeta
        os.makedirs(carpeta, exist_ok=True)

    def ping(self):
        return {"carpeta": os.path.abspath(self.base)}

    def listar(self, carpeta):
        salida = set()
        raiz = os.path.join(self.base, carpeta)
        for d, _, fs in os.walk(raiz):
            for f in fs:
                salida.add(os.path.relpath(os.path.join(d, f), raiz).replace("\\", "/"))
        return salida

    def guardar(self, ruta, datos, mime):
        p = os.path.join(self.base, *ruta.split("/"))
        os.makedirs(os.path.dirname(p), exist_ok=True)
        with open(p, "wb") as f:
            f.write(datos)

    def limpiar(self, conservar=60):
        pass


# --------------------------------------------------------------------------- archivos del respaldo
def a_csv(filas, columnas=None):
    if columnas is None:
        columnas = []
        for f in filas:
            for k in f:
                if k not in columnas:
                    columnas.append(k)
    s = io.StringIO()
    w = csv.writer(s, lineterminator="\n")
    w.writerow(columnas)
    for f in filas:
        w.writerow([_celda(f.get(c)) for c in columnas])
    return ("﻿" + s.getvalue()).encode("utf-8")      # BOM: Excel abre bien los acentos


def _celda(v):
    if v is None:
        return ""
    if isinstance(v, (list, dict)):
        return json.dumps(v, ensure_ascii=False)
    return v


def a_xlsx(hojas):
    from openpyxl import Workbook
    from openpyxl.utils import get_column_letter
    wb = Workbook()
    wb.remove(wb.active)
    for nombre, filas in hojas.items():
        ws = wb.create_sheet(nombre[:31])
        columnas = []
        for f in filas:
            for k in f:
                if k not in columnas:
                    columnas.append(k)
        ws.append(columnas or ["(sin datos)"])
        for f in filas:
            ws.append([_celda(f.get(c)) if not isinstance(_celda(f.get(c)), str) else _celda(f.get(c))[:32000] for c in columnas])
        ws.freeze_panes = "A2"
        for i, c in enumerate(columnas[:40], 1):
            ws.column_dimensions[get_column_letter(i)].width = min(28, max(10, len(str(c)) + 2))
    b = io.BytesIO()
    wb.save(b)
    return b.getvalue()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--local", help="carpeta local en vez de Google Drive (para probar)")
    ap.add_argument("--sin-archivos", action="store_true", help="no copiar fotos ni audios")
    args = ap.parse_args()

    url = os.environ.get("SUPABASE_URL", "").strip().rstrip("/")
    clave = os.environ.get("SUPABASE_SERVICE_KEY", "").strip()
    if not url or not clave:
        salir("Faltan SUPABASE_URL y SUPABASE_SERVICE_KEY.")
    if args.local:
        destino = Local(args.local)
    else:
        hook = os.environ.get("DRIVE_WEBHOOK_URL", "").strip()
        token = os.environ.get("DRIVE_TOKEN", "").strip()
        if not hook or not token:
            salir("Faltan los secretos DRIVE_WEBHOOK_URL y DRIVE_TOKEN (vea LEEME_RESPALDO.md).")
        destino = Drive(hook, token)

    ahora = datetime.now(LIMA)
    dia = ahora.strftime("%Y-%m-%d")
    errores = []
    try:
        info = destino.ping()
    except Exception as e:
        salir(f"No se pudo hablar con Drive: {e}")
    carpeta = info.get("carpeta", "")
    print(f"Destino listo: {carpeta}")

    print("Leyendo la nube...")
    datos = {t: leer_tabla(url, clave, t, "inicio_ms.asc" if t == "mediciones" else None) for t in TABLAS}
    meds = datos["mediciones"]
    print(f"  {len(meds)} mediciones")

    # ---- integridad
    ok = dif = sin = 0
    manifiesto, lineas = [], []
    for m in meds:
        est, calc = estado_huella(m)
        ok += est == "OK"
        dif += est == "DIFIERE"
        sin += est == "SIN_HUELLA"
        if m.get("huella_sha256"):
            lineas.append(f"{m['uuid']}:{m['huella_sha256']}")
        manifiesto.append({
            "uuid": m.get("uuid"), "proyecto": m.get("proyecto"), "punto": m.get("punto"),
            "inicio_ms": m.get("inicio_ms"), "eliminada": m.get("eliminada"),
            "huella_guardada": m.get("huella_sha256") or "", "huella_recalculada": calc, "estado": est,
            "fotos": len(m.get("fotos") or []), "audio": m.get("audio_clip") or "",
        })
    huella_global = hashlib.sha256("\n".join(sorted(lineas)).encode()).hexdigest()
    if dif:
        print(f"AVISO: {dif} medicion(es) no coinciden con su huella: se modificaron despues de enviarse.")

    # ---- archivos de datos del dia
    nuevos = nbytes = 0
    resumen = {"fecha": dia, "mediciones": len(meds), "huella_ok": ok, "huella_difiere": dif, "huella_sin": sin,
               "huella_global": huella_global, "generado": ahora.isoformat()}
    paquete = {
        f"datos/{dia}/mediciones.csv": (a_csv(meds), "text/csv"),
        f"datos/{dia}/manifiesto.csv": (a_csv(manifiesto), "text/csv"),
        f"datos/{dia}/resumen.json": (json.dumps(resumen, ensure_ascii=False, indent=2).encode(), "application/json"),
    }
    try:
        paquete[f"datos/{dia}/SONOMIN_datos.xlsx"] = (
            a_xlsx({t.capitalize(): f for t, f in datos.items()}),
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    except Exception as e:
        errores.append(f"xlsx: {e}")
    for ruta, (contenido, mime) in paquete.items():
        if len(contenido) > MAX_ARCHIVO:
            errores.append(f"{ruta}: demasiado grande ({len(contenido) // 1048576} MB)")
            continue
        try:
            destino.guardar(ruta, contenido, mime)
            nuevos += 1
            nbytes += len(contenido)
            print(f"  guardado {ruta} ({len(contenido) // 1024} KB)")
        except Exception as e:
            errores.append(f"{ruta}: {e}")

    # ---- fotos y audios nuevos
    n_fotos = n_audios = 0
    if not args.sin_archivos:
        for bucket, extractor in (("fotos", lambda m: list(m.get("fotos") or [])),
                                  ("audios", lambda m: [m["audio_clip"]] if m.get("audio_clip") else [])):
            rutas = sorted({r for m in meds for r in extractor(m)})
            try:
                ya = destino.listar(bucket)
            except Exception as e:
                errores.append(f"listar {bucket}: {e}")
                continue
            faltan = [r for r in rutas if r not in ya]
            print(f"  {bucket}: {len(rutas)} en la nube, {len(faltan)} por copiar")
            for r in faltan:
                try:
                    cont = descargar_objeto(url, clave, bucket, r)
                    if cont is None:
                        errores.append(f"{bucket}/{r}: no se pudo descargar")
                        continue
                    if len(cont) > MAX_ARCHIVO:
                        errores.append(f"{bucket}/{r}: demasiado grande")
                        continue
                    destino.guardar(f"{bucket}/{r}", cont, "image/jpeg" if bucket == "fotos" else "audio/wav")
                    nuevos += 1
                    nbytes += len(cont)
                    if bucket == "fotos":
                        n_fotos += 1
                    else:
                        n_audios += 1
                except Exception as e:
                    errores.append(f"{bucket}/{r}: {e}")
    destino.limpiar(60)

    estado = "OK" if not errores else ("PARCIAL" if nuevos else "ERROR")
    fila = {
        "destino": "LOCAL" if args.local else "DRIVE", "estado": estado, "mediciones": len(meds),
        "fotos": n_fotos, "audios": n_audios, "archivos_nuevos": nuevos, "bytes": nbytes,
        "huella_ok": ok, "huella_difiere": dif, "huella_sin": sin, "huella_global": huella_global,
        "carpeta": carpeta, "detalle": ("; ".join(errores)[:900]) if errores else f"Respaldo {dia} completo",
    }
    r = requests.post(f"{url}/rest/v1/respaldos", headers=cab(clave, {"Content-Type": "application/json", "Prefer": "return=minimal"}),
                      data=json.dumps(fila), timeout=30)
    if r.status_code >= 300:
        print(f"AVISO: no se pudo anotar en la tabla respaldos (HTTP {r.status_code}); ejecute ampliacion_v7_respaldo.sql")
    print(f"Resultado: {estado} · {nuevos} archivos nuevos · integridad OK {ok} / difiere {dif} / sin huella {sin}")
    for e in errores:
        print("  - " + e, file=sys.stderr)
    if estado == "ERROR":
        sys.exit(1)


if __name__ == "__main__":
    main()
