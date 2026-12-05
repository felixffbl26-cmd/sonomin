/* Vista RESPALDO (solo administrador): estado de la copia nocturna de la nube a Google Drive y de la integridad
 * de los datos. Los respaldos los hace GitHub Actions (procesamiento/respaldo_drive.py) y anota cada corrida en la tabla `respaldos`. */
(function (raiz) {
  "use strict";
  const { el, fechaHora, miles } = raiz.SON_G;
  const U = raiz.SON_U, D = raiz.SON_DATOS;
  raiz.SON_VISTAS = raiz.SON_VISTAS || {};

  const ESTADOS = { OK: ["Completo", "LEIDA"], PARCIAL: ["Con avisos", "RECIBIDA"], ERROR: ["Falló", "PENDIENTE"] };
  const mb = (b) => (b >= 1e6 ? (b / 1e6).toFixed(1) + " MB" : Math.max(1, Math.round((b || 0) / 1024)) + " KB");
  const enlaceSeguro = (u) => /^https:\/\/(drive|docs)\.google\.com\//.test(u || "");

  async function montar(cont) {
    cont.replaceChildren(el("div", { class: "tarjeta" }, el("p", { class: "mudo", texto: "Cargando…" })));
    const repo = (raiz.SONOMIN_CONFIG || {}).GITHUB_REPO || "";
    let filas = null, error = "";
    try { filas = await D.respaldos(); } catch (e) { error = e.message; }
    const nodo = el("div");
    if (!D.enNube) nodo.appendChild(el("div", { class: "caja-aviso info", texto: "Modo demostración: datos de ejemplo. El respaldo real lo hace GitHub Actions cada noche." }));
    if (error) { nodo.appendChild(el("div", { class: "caja-aviso grave", texto: "No se pudo leer la bitácora: " + error })); cont.replaceChildren(nodo); return; }
    if (filas === null) {
      nodo.appendChild(el("div", { class: "caja-aviso", texto: "Falta ejecutar supabase/ampliacion_v7_respaldo.sql en Supabase (SQL Editor). Mientras tanto la app y el tablero siguen funcionando igual; solo no se verá esta bitácora." }));
      cont.replaceChildren(nodo); return;
    }
    nodo.appendChild(el("p", { class: "sub", texto: "Cada noche (02:30, hora de Perú) se copia a la carpeta «SONOMIN respaldo» de su Google Drive: todas las mediciones en CSV y Excel, el manifiesto de huellas SHA-256 y las fotos y audios nuevos. Aquí ve si salió bien." }));

    const ult = filas[0];
    const acciones = el("div", { class: "fila", style: "gap:8px;flex-wrap:wrap;margin:10px 0" });
    if (repo) acciones.appendChild(el("a", { class: "boton", href: "https://github.com/" + repo + "/actions/workflows/respaldo.yml", target: "_blank", rel: "noopener noreferrer" }, "Respaldar ahora (abre GitHub › Run workflow)"));
    if (ult && enlaceSeguro(ult.carpeta)) acciones.appendChild(el("a", { class: "boton sec", href: ult.carpeta, target: "_blank", rel: "noopener noreferrer" }, "Abrir carpeta en Drive"));
    nodo.appendChild(acciones);

    if (!ult) {
      nodo.appendChild(el("div", { class: "caja-aviso", texto: "Todavía no se ejecutó ningún respaldo. Lance el primero con el botón de arriba o espere a la noche." }));
      cont.replaceChildren(nodo); return;
    }
    const antig = Date.now() - Date.parse(ult.creado);
    if (antig > 36 * 3600e3) nodo.appendChild(el("div", { class: "caja-aviso grave", texto: "El último respaldo fue " + U.hace(Date.parse(ult.creado)) + ". Revise la pestaña Actions de GitHub: puede faltar un secreto o haber caducado algo." }));
    if (ult.estado !== "OK") nodo.appendChild(el("div", { class: "caja-aviso grave", texto: "El último respaldo no terminó bien: " + (ult.detalle || "sin detalle") }));
    if ((ult.huella_difiere || 0) > 0) nodo.appendChild(el("div", { class: "caja-aviso grave", texto: ult.huella_difiere + " medición(es) tienen una huella que ya no coincide: se modificaron después de salir del celular. Abra la medición en la pestaña Mediciones para ver cuál." }));

    const kpis = el("div", { class: "rejilla cols-4" },
      U.kpi("Último respaldo", U.hace(Date.parse(ult.creado)), fechaHora(Date.parse(ult.creado)), ult.estado === "OK" ? "" : "c-EXCEDE"),
      U.kpi("Mediciones respaldadas", miles(ult.mediciones || 0), (ult.fotos || 0) + " fotos y " + (ult.audios || 0) + " audios nuevos"),
      U.kpi("Integridad verificada", miles(ult.huella_ok || 0), (ult.huella_difiere || 0) + " no coinciden · " + (ult.huella_sin || 0) + " sin huella (antiguas)", (ult.huella_difiere || 0) > 0 ? "c-EXCEDE" : ""),
      U.kpi("Archivos nuevos", miles(ult.archivos_nuevos || 0), mb(ult.bytes)));
    nodo.appendChild(kpis);

    nodo.appendChild(el("h2", { style: "margin:18px 0 6px", texto: "Historial de respaldos" }));
    nodo.appendChild(el("div", { class: "tabla-caja" }, el("table", null,
      el("thead", null, el("tr", null, ["Fecha", "Estado", "Mediciones", "Archivos nuevos", "Tamaño", "Integridad OK / difiere / sin huella", "Huella global"].map((t) => el("th", { texto: t })))),
      el("tbody", null, filas.map((f) => el("tr", null,
        el("td", { texto: fechaHora(Date.parse(f.creado)) }),
        el("td", null, el("span", { class: "estado-al " + (ESTADOS[f.estado] || ["", ""])[1], texto: (ESTADOS[f.estado] || [f.estado])[0] }), f.detalle && f.estado !== "OK" ? el("div", { class: "mudo", style: "font-size:12px", texto: f.detalle }) : null),
        el("td", { class: "num", texto: miles(f.mediciones || 0) }),
        el("td", { class: "num", texto: miles(f.archivos_nuevos || 0) }),
        el("td", { class: "num", texto: mb(f.bytes) }),
        el("td", { class: "num", texto: (f.huella_ok || 0) + " / " + (f.huella_difiere || 0) + " / " + (f.huella_sin || 0) }),
        el("td", { class: "num", style: "font-size:11.5px", texto: (f.huella_global || "").slice(0, 12) + "…" })))))));
    nodo.appendChild(el("p", { class: "mudo", style: "font-size:12.5px;margin-top:8px", texto: "La huella global es el SHA-256 de todas las huellas del día: si dos respaldos con las mismas mediciones muestran huellas globales distintas, algún dato cambió." }));
    cont.replaceChildren(nodo);
  }

  raiz.SON_VISTAS.respaldo = { render: (cont) => { montar(cont); } };
})(window);
