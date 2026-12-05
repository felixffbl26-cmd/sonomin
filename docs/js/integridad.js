/* SONOMIN · integridad de los datos: huella SHA-256 de cada medicion.
 * La app calcula la huella en el celular al medir; aqui y en el respaldo nocturno (respaldo_drive.py) se vuelve a
 * calcular con exactamente la misma receta. Si coincide, el dato no cambio desde que salio del celular.
 * La receta debe ser identica a Huella.cadena() de la app (Espectro.kt). */
(function (raiz) {
  "use strict";
  const SEP = "\u001f";
  const CENTROS = [31.5, 40, 50, 63, 80, 100, 125, 160, 200, 250, 315, 400, 500, 630, 800, 1000, 1250, 1600, 2000, 2500, 3150, 4000, 5000, 6300, 8000, 10000, 12500, 16000];
  const c2 = (v) => Math.floor(Number(v || 0) * 100 + 0.5);

  function cadena(f) {
    return ["v1", f.uuid || "", Math.trunc(Number(f.inicio_ms || 0)), Math.floor(Number(f.duracion_s || 0) * 1000 + 0.5),
      f.proyecto || "", f.punto || "", c2(f.leq_dba), c2(f.lmax_dba), c2(f.lmin_dba), c2(f.l10_dba), c2(f.l50_dba), c2(f.l90_dba),
      c2(f.offset_cal_db), f.calibrado ? "1" : "0", f.serie_1s || "", f.espectro_tercios || "", f.evaluador || ""].map(String).join(SEP);
  }

  async function sha256(texto) {
    if (!raiz.crypto || !raiz.crypto.subtle) throw new Error("Este navegador no permite calcular SHA-256 en una página sin HTTPS.");
    const b = await raiz.crypto.subtle.digest("SHA-256", new TextEncoder().encode(texto));
    return Array.from(new Uint8Array(b)).map((x) => x.toString(16).padStart(2, "0")).join("");
  }

  const huella = (f) => sha256(cadena(f));

  /** {estado: "OK" | "DIFIERE" | "SIN_HUELLA", calculada} */
  async function verificar(f) {
    const guardada = String(f.huella_sha256 || "").trim().toLowerCase();
    if (!guardada) return { estado: "SIN_HUELLA", calculada: "" };
    const calculada = await huella(f);
    return { estado: calculada === guardada ? "OK" : "DIFIERE", calculada };
  }

  /** "31.5|40..." -> [numeros] o null */
  function leerEspectro(txt) {
    if (!txt) return null;
    const v = String(txt).split("|").map(Number);
    return v.length === CENTROS.length && v.every((x) => Number.isFinite(x)) ? v : null;
  }

  const etiquetaBanda = (c) => (c >= 1000 ? (c / 1000) + "k" : String(c));

  raiz.SON_INTEGRIDAD = { CENTROS, cadena, sha256, huella, verificar, leerEspectro, etiquetaBanda };
})(window);
