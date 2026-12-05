/* SONOMIN · acceso a datos: Supabase (nube) o datos sinteticos (demostracion).
 * Todo lo que llega de la base de datos se trata como texto: las vistas lo insertan con textContent. */
(function (raiz) {
  "use strict";
  const CFG = raiz.SONOMIN_CONFIG || {};
  const params = new URLSearchParams(location.search);
  const forzarDemo = params.get("demo") === "1";
  const enNube = !!(CFG.SUPABASE_URL && CFG.SUPABASE_ANON_KEY) && !forzarDemo;

  // Se omite serie_1s del listado (pesa) y se pide al abrir una medicion.
  const COLUMNAS = [
    "uuid", "proyecto", "proyecto_id", "modo", "recorrido_id", "secuencia", "inicio_ms", "fecha_hora", "turno_eca", "ambito", "punto", "estacion", "labor",
    "fuente_ruido", "este", "norte", "cota", "tipo_cota", "zona_utm", "latitud", "longitud", "origen_posicion", "precision_m", "duracion_s",
    "leq_dba", "lmax_dba", "lmin_dba", "l10_dba", "l50_dba", "l90_dba", "zona_eca", "limite_eca_dba", "limite_ocupacional_dba",
    "tiempo_permitido_h", "horas_exposicion", "dosis_pct", "offset_cal_db", "calibrado", "saturacion_pct", "fuente_audio", "evaluador",
    "observacion", "fotos", "foto_sellada", "eliminada", "eliminada_en", "eliminada_por", "eliminada_motivo",
  ].join(",");

  const D = { modo: enNube ? "nube" : "demo", cliente: null, _cacheFotos: new Map(), _demo: null, usuarioId: null };

  if (enNube) {
    D.cliente = raiz.supabase.createClient(CFG.SUPABASE_URL, CFG.SUPABASE_ANON_KEY, {
      auth: { persistSession: true, autoRefreshToken: true, detectSessionInUrl: true },
      realtime: { params: { eventsPerSecond: 20 } },
    });
  }
  const exigir = ({ data, error }) => { if (error) throw new Error(error.message); return data; };

  // --------------------------------------------------------------- sesion
  D.sesionActual = async function () {
    if (!enNube) return { demo: true, email: "demostración", rol: "admin" };
    const { data } = await D.cliente.auth.getSession();
    if (!data || !data.session) return null;
    D.usuarioId = data.session.user.id;
    return { email: data.session.user.email, userId: data.session.user.id };
  };

  /** Rol del usuario que inicio sesion (null si aun no fue aprobado). */
  D.miRol = async function () {
    if (!enNube) return "admin";
    const { data, error } = await D.cliente.from("perfiles").select("rol").eq("user_id", D.usuarioId).maybeSingle();
    if (error) throw new Error(error.message);
    return data ? data.rol : null;
  };

  D.entrar = async function (correo, clave) {
    if (!enNube) return { email: "demostración", rol: "admin" };
    const { data, error } = await D.cliente.auth.signInWithPassword({ email: correo, password: clave });
    if (error) {
      const m = error.message || "";
      if (/invalid login credentials/i.test(m)) throw new Error("Correo o contraseña incorrectos.");
      if (/email not confirmed/i.test(m)) throw new Error("Primero confirme su correo: revise su bandeja de entrada (y la carpeta de spam).");
      throw new Error(m);
    }
    D.usuarioId = data.user.id;
    const rol = await D.miRol();
    if (!rol) {
      await D.cliente.auth.signOut();
      throw new Error("Su cuenta existe, pero el administrador todavía no le dio acceso. Cuando lo apruebe podrá entrar.");
    }
    D.rol = rol;
    return { email: data.user.email, rol };
  };

  /** Crea la cuenta; queda sin rol (no ve nada) hasta que el administrador la apruebe. */
  D.solicitarAcceso = async function ({ nombre, correo, clave, motivo }) {
    if (!enNube) return { confirmar: false, demo: true };
    const { data, error } = await D.cliente.auth.signUp({
      email: correo, password: clave,
      options: { data: { nombre, motivo }, emailRedirectTo: location.origin + location.pathname },
    });
    if (error) {
      if (/already registered|already exists/i.test(error.message)) throw new Error("Ese correo ya tiene una cuenta. Use «Entrar» o pida al administrador que la apruebe.");
      if (/password/i.test(error.message)) throw new Error("La contraseña debe tener al menos 8 caracteres.");
      if (/signups not allowed|signup is disabled/i.test(error.message)) throw new Error("El registro está cerrado. Pida al administrador que le cree una cuenta.");
      throw new Error(error.message);
    }
    const confirmar = !data.session;
    if (data.session) await D.cliente.auth.signOut();
    return { confirmar };
  };

  D.salir = async function () { if (enNube) await D.cliente.auth.signOut(); };

  // ---------------------------------------------------------- mediciones
  D.cargarMediciones = async function () {
    if (!enNube) {
      if (!D._demo) D._demo = raiz.SON_DEMO.generar();
      return D._demo.slice();
    }
    const todas = [], bloque = 1000;
    for (let desde = 0; ; desde += bloque) {
      const data = exigir(await D.cliente.from("mediciones").select(COLUMNAS)
        .order("inicio_ms", { ascending: false }).range(desde, desde + bloque - 1));
      todas.push(...data);
      if (data.length < bloque) break;
    }
    return todas;
  };

  D.cargarSerie = async function (uuid) {
    if (!enNube) { const f = (D._demo || []).find((x) => x.uuid === uuid); return f ? f.serie_1s : ""; }
    const { data } = await D.cliente.from("mediciones").select("serie_1s").eq("uuid", uuid).maybeSingle();
    return data ? data.serie_1s || "" : "";
  };

  // ------------------------------------------------- espectro, huella, audio (app 2.2) y respaldo
  function espectroDemo(f) {
    let h = 0; for (const c of f.uuid) h = (h * 31 + c.charCodeAt(0)) >>> 0;
    const azar = () => { h = (h * 1664525 + 1013904223) >>> 0; return h / 4294967296; };
    return raiz.SON_INTEGRIDAD.CENTROS.map((c, i) => (f.leq_dba - 6 + 9 * Math.exp(-Math.pow((i - 15) / 6, 2)) - Math.max(0, i - 20) * 1.8 + (azar() - 0.5) * 2.4).toFixed(1)).join("|");
  }

  /** Fila completa de una medicion con los campos de la app 2.2 (espectro, huella, audio); null si la base aun no los tiene. */
  D.detalleExtra = async function (uuid) {
    if (!enNube) {
      const f = (D._demo || []).find((x) => x.uuid === uuid);
      if (!f) return null;
      const c = Object.assign({}, f);
      c.espectro_tercios = espectroDemo(f);
      c.huella_sha256 = await raiz.SON_INTEGRIDAD.huella(c);
      if (f.leq_dba >= 70) c.audio_clip = "demo/" + uuid + ".wav";
      return c;
    }
    const { data, error } = await D.cliente.from("mediciones").select("*").eq("uuid", uuid).maybeSingle();
    if (error) throw new Error(error.message);
    return data;
  };

  D.urlAudio = async function (ruta) {
    if (!enNube) {
      // clip de demostracion: ruido de banda ancha de 3 s generado aqui mismo (WAV mono 16 bit)
      const fs = 22050, n = fs * 3, b = new DataView(new ArrayBuffer(44 + n * 2));
      const t = (o, s) => { for (let i = 0; i < s.length; i++) b.setUint8(o + i, s.charCodeAt(i)); };
      t(0, "RIFF"); b.setUint32(4, 36 + n * 2, true); t(8, "WAVEfmt "); b.setUint32(16, 16, true); b.setUint16(20, 1, true); b.setUint16(22, 1, true);
      b.setUint32(24, fs, true); b.setUint32(28, fs * 2, true); b.setUint16(32, 2, true); b.setUint16(34, 16, true); t(36, "data"); b.setUint32(40, n * 2, true);
      for (let i = 0; i < n; i++) b.setInt16(44 + i * 2, Math.round(((Math.random() - 0.5) * 0.35 + 0.25 * Math.sin(i * 0.12)) * 20000), true);
      return URL.createObjectURL(new Blob([b.buffer], { type: "audio/wav" }));
    }
    const { data, error } = await D.cliente.storage.from("audios").createSignedUrl(ruta, 3600);
    if (error || !data) throw new Error(error ? error.message : "No se pudo abrir el audio");
    return data.signedUrl;
  };

  /** Bitacora de respaldos a Drive (solo administrador). Devuelve null si falta ejecutar el SQL v7. */
  D.respaldos = async function () {
    if (!enNube) {
      const t = (d) => new Date(Date.now() - d * 86400000 - 3.6e6).toISOString();
      return [0, 1, 2, 3, 4, 5].map((d, i) => ({ id: 6 - i, creado: t(d), destino: "DRIVE", estado: d === 3 ? "PARCIAL" : "OK", mediciones: 480 - d * 7, fotos: d === 0 ? 14 : 9, audios: d === 0 ? 1 : 0,
        archivos_nuevos: 4 + (d === 0 ? 15 : 9), bytes: 18e6 - d * 2e6, huella_ok: 430 - d * 6, huella_difiere: 0, huella_sin: 50 - d, huella_global: "9f2c" + d + "e1b7a40c55d1e0f3a9c2b6d84170e5f3ab29c8d7e61f40a93b5c2d8e7f10a6" + d, carpeta: "https://drive.google.com/drive/folders/demo",
        detalle: d === 3 ? "fotos/demo/a.jpg: no se pudo descargar" : "Respaldo completo" }));
    }
    const { data, error } = await D.cliente.from("respaldos").select("*").order("creado", { ascending: false }).limit(60);
    if (error) { if (/respaldos|schema cache|does not exist/i.test(error.message)) return null; throw new Error(error.message); }
    return data;
  };

  D.cargarInformes = async function () {
    if (!enNube) return [];
    return exigir(await D.cliente.from("informes").select("*").order("creado", { ascending: false }).limit(50));
  };

  // ------------------------------------------------- tiempo real: estado
  D.cargarVivos = async function () {
    if (!enNube) return [];
    return exigir(await D.cliente.from("vivo").select("*"));
  };

  D.cargarEventos = async function () {
    if (!enNube) { if (!D._demo) D._demo = raiz.SON_DEMO.generar(); return raiz.SON_DEMO.eventosDe(D._demo); }
    return exigir(await D.cliente.from("eventos").select("*").order("id", { ascending: false }).limit(500));
  };

  D.cargarPosiciones = async function (horas = 12) {
    if (!enNube) return [];
    const desde = new Date(Date.now() - horas * 3600000).toISOString();
    return exigir(await D.cliente.from("posiciones").select("dispositivo_id,proyecto,punto,latitud,longitud,nivel_dba,creado")
      .gte("creado", desde).order("creado", { ascending: true }).limit(8000));
  };

  // ------------------------------------------------------------ proyectos
  D.cargarProyectosMeta = async function () {
    if (!enNube) { if (!D._meta) D._meta = raiz.SON_DEMO.proyectosMeta(); return D._meta.slice(); }
    return exigir(await D.cliente.from("proyectos_meta").select("*"));
  };

  D.guardarProyectoMeta = async function (m) {
    const fila = { ...m, actualizado: new Date().toISOString() };
    if (!enNube) {
      D._meta = (D._meta || []).filter((x) => x.proyecto !== m.proyecto).concat([fila]);
      return fila;
    }
    exigir(await D.cliente.from("proyectos_meta").upsert(fila, { onConflict: "proyecto" }));
    return fila;
  };

  // ------------------------------------------------------------- accesos
  D.usuarios = async function () {
    if (!enNube) { if (!D._usuarios) D._usuarios = raiz.SON_DEMO.usuarios(); return D._usuarios.map((u) => ({ ...u })); }
    return exigir(await D.cliente.rpc("usuarios_acceso"));
  };

  /** Proyectos que el administrador asigno a este usuario (lector o celular). */
  D.misProyectos = async function () {
    if (!enNube) return null;
    const data = exigir(await D.cliente.rpc("mis_proyectos"));
    return (data || []).map((x) => (typeof x === "string" ? x : x.mis_proyectos)).filter(Boolean);
  };

  D.asignarProyectos = async function (usuario, proyectos) {
    if (!enNube) {
      const u = (D._usuarios || []).find((x) => x.user_id === usuario);
      if (u) u.proyectos = proyectos.slice();
      auditarDemo("PROYECTO_ASIGNADO", u ? u.email : usuario, { proyecto: proyectos.join(", ") });
      return;
    }
    exigir(await D.cliente.rpc("asignar_proyectos", { p_usuario: usuario, p_proyectos: proyectos }));
  };

  D.asignarRol = async function (usuario, rol) {
    if (!enNube) {
      const u = (D._usuarios || []).find((x) => x.user_id === usuario);
      if (u) u.rol = rol || null;
      return;
    }
    exigir(await D.cliente.rpc("asignar_rol", { p_usuario: usuario, p_rol: rol || null }));
  };

  // ------------------------------------------------------------- papelera
  // Solo el administrador. La base de datos lo vuelve a verificar y deja constancia en la auditoria.
  function auditarDemo(accion, objeto, detalle) {
    D._audit = D._audit || [];
    const fila = { id: (D._audit[0] ? D._audit[0].id : 0) + 1, creado: new Date().toISOString(), usuario_email: "demostración", accion, objeto, detalle: detalle || {} };
    D._audit.unshift(fila);
    if (D._alAuditoria) D._alAuditoria(fila);
    return fila;
  }
  D.moverPapelera = async function (m, motivo) {
    if (!enNube) {
      const f = (D._demo || []).find((x) => x.uuid === m.uuid);
      if (f) Object.assign(f, { eliminada: true, eliminada_en: new Date().toISOString(), eliminada_por: "demostración", eliminada_motivo: motivo });
      auditarDemo("MEDICION_A_PAPELERA", m.uuid, { proyecto: m.proyecto, punto: m.punto, leq_dba: m.leq, motivo });
      return f;
    }
    exigir(await D.cliente.rpc("papelera_medicion", { p_uuid: m.uuid, p_motivo: motivo }));
  };
  D.restaurar = async function (m) {
    if (!enNube) {
      const f = (D._demo || []).find((x) => x.uuid === m.uuid);
      if (f) Object.assign(f, { eliminada: false, eliminada_en: null, eliminada_por: null, eliminada_motivo: null });
      auditarDemo("MEDICION_RESTAURADA", m.uuid, { proyecto: m.proyecto, punto: m.punto, leq_dba: m.leq });
      return f;
    }
    exigir(await D.cliente.rpc("restaurar_medicion", { p_uuid: m.uuid }));
  };
  /** Borra para siempre: primero sus fotos y luego la fila (solo si ya esta en la papelera). */
  D.eliminarDefinitivo = async function (m) {
    if (!enNube) {
      D._demo = (D._demo || []).filter((x) => x.uuid !== m.uuid);
      auditarDemo("MEDICION_ELIMINADA_DEFINITIVA", m.uuid, { proyecto: m.proyecto, punto: m.punto, leq_dba: m.leq, motivo: m.eliminada_motivo });
      return;
    }
    const fotos = (m.fotos || []).filter(Boolean);
    if (fotos.length) {
      const { error } = await D.cliente.storage.from("fotos").remove(fotos);
      if (error) throw new Error("No se pudieron borrar las fotos: " + error.message);
    }
    exigir(await D.cliente.rpc("eliminar_medicion_definitiva", { p_uuid: m.uuid }));
  };

  // ------------------------------------------------------------ auditoria
  D.cargarAuditoria = async function (limite = 2000) {
    if (!enNube) {
      if (!D._audit) {
        const t = (h) => new Date(Date.now() - h * 3600000).toISOString();
        D._audit = [
          { id: 4, creado: t(0.05), usuario_email: "admin@ejemplo.pe", accion: "INGRESO", objeto: null, detalle: { rol: "admin" } },
          { id: 3, creado: t(3), usuario_email: "admin@ejemplo.pe", accion: "ACCESO_OTORGADO", objeto: "ingeniero@ejemplo.pe", detalle: { rol: "lector" } },
          { id: 2, creado: t(26), usuario_email: "admin@ejemplo.pe", accion: "PLAN_PROYECTO_EDITADO", objeto: "DEMO · Planta y talleres", detalle: { objetivo_puntos: 4 } },
          { id: 1, creado: t(50), usuario_email: "ingeniero@ejemplo.pe", accion: "INGRESO", objeto: null, detalle: { rol: "lector" } },
        ];
      }
      return D._audit.slice();
    }
    return exigir(await D.cliente.from("auditoria").select("*").order("id", { ascending: false }).limit(limite));
  };
  /** Registra en la auditoria una accion hecha en el tablero (ingreso, informe, exportacion). Nunca interrumpe al usuario. */
  D.registrar = async function (accion, detalle) {
    try {
      if (!enNube) { auditarDemo(accion, null, detalle); return; }
      await D.cliente.rpc("registrar_accion", { p_accion: accion, p_detalle: detalle || {} });
    } catch (e) { /* la auditoria nunca bloquea el trabajo */ }
  };

  // --------------------------------------------------------------- fotos
  D.urlFotos = async function (rutas) {
    const ahora = Date.now(), salida = new Map(), faltan = [];
    for (const r of rutas) {
      const c = D._cacheFotos.get(r);
      if (c && c.vence > ahora) salida.set(r, c.url);
      else faltan.push(r);
    }
    if (!faltan.length) return salida;
    if (!enNube) {
      faltan.forEach((r) => {
        const uuid = r.replace(/^demo\//, "").replace(/\.jpg$/, "");
        const fila = (D._demo || []).find((x) => x.uuid === uuid);
        const url = raiz.SON_DEMO.fotoDemo(uuid, fila);
        D._cacheFotos.set(r, { url, vence: ahora + 3.6e6 }); salida.set(r, url);
      });
      return salida;
    }
    const { data, error } = await D.cliente.storage.from("fotos").createSignedUrls(faltan, 3600);
    if (!error && data) data.forEach((d) => {
      if (d.signedUrl) { D._cacheFotos.set(d.path, { url: d.signedUrl, vence: ahora + 3.3e6 }); salida.set(d.path, d.signedUrl); }
    });
    return salida;
  };

  D.urlInforme = async function (ruta) {
    if (!enNube) return null;
    const { data } = await D.cliente.storage.from("informes").createSignedUrl(ruta, 3600);
    return data ? data.signedUrl : null;
  };

  // ------------------------------------------------------------ tiempo real
  /* cb: { onMedicion, onVivo, onEvento, onInforme, onProyectoMeta, onEstado(texto, bueno) } */
  D.suscribir = function (cb) {
    if (!enNube) return iniciarSimulacion(cb);
    let conectado = false, ultimoEvento = 0, ultimaMedicion = 0;
    D._marcas = (ev, med) => { ultimoEvento = Math.max(ultimoEvento, ev || 0); ultimaMedicion = Math.max(ultimaMedicion, med || 0); };
    const canal = D.cliente.channel("sonomin-" + Math.random().toString(36).slice(2))
      .on("postgres_changes", { event: "*", schema: "public", table: "vivo" }, (p) => p.new && p.new.id && cb.onVivo(p.new))
      .on("postgres_changes", { event: "INSERT", schema: "public", table: "mediciones" }, (p) => { ultimaMedicion = Math.max(ultimaMedicion, p.new.inicio_ms || 0); cb.onMedicion(p.new); })
      .on("postgres_changes", { event: "UPDATE", schema: "public", table: "mediciones" }, (p) => cb.onMedicionCambio && p.new && cb.onMedicionCambio(p.new))
      .on("postgres_changes", { event: "DELETE", schema: "public", table: "mediciones" }, (p) => cb.onMedicionBorrada && p.old && cb.onMedicionBorrada(p.old.uuid))
      .on("postgres_changes", { event: "INSERT", schema: "public", table: "auditoria" }, (p) => cb.onAuditoria && cb.onAuditoria(p.new))
      .on("postgres_changes", { event: "INSERT", schema: "public", table: "eventos" }, (p) => { ultimoEvento = Math.max(ultimoEvento, p.new.id || 0); cb.onEvento && cb.onEvento(p.new); })
      .on("postgres_changes", { event: "INSERT", schema: "public", table: "informes" }, (p) => cb.onInforme && cb.onInforme(p.new))
      .on("postgres_changes", { event: "*", schema: "public", table: "proyectos_meta" }, (p) => cb.onProyectoMeta && cb.onProyectoMeta(p.new && p.new.proyecto ? p.new : null, p.old))
      .subscribe((estado) => {
        conectado = estado === "SUBSCRIBED";
        if (conectado) cb.onEstado("En línea · tiempo real", true);
        else if (estado === "CHANNEL_ERROR" || estado === "TIMED_OUT") cb.onEstado("Tiempo real interrumpido · reintentando", false);
        else if (estado === "CLOSED") cb.onEstado("Desconectado", false);
      });
    // Respaldo: el estado de los celulares se relee cada 15 s; si el canal cae, tambien eventos y mediciones nuevas.
    const respaldo = setInterval(async () => {
      try {
        const vivos = await D.cargarVivos();
        vivos.forEach((v) => cb.onVivo(v, true));
        if (!conectado) {
          const ev = exigir(await D.cliente.from("eventos").select("*").gt("id", ultimoEvento).order("id").limit(200));
          ev.forEach((e) => { ultimoEvento = Math.max(ultimoEvento, e.id); cb.onEvento && cb.onEvento(e); });
          const meds = exigir(await D.cliente.from("mediciones").select(COLUMNAS).gt("inicio_ms", ultimaMedicion).order("inicio_ms").limit(200));
          meds.forEach((m) => { ultimaMedicion = Math.max(ultimaMedicion, m.inicio_ms || 0); cb.onMedicion(m); });
        }
      } catch (e) { /* sin red: se reintenta en el siguiente ciclo */ }
    }, 15000);
    return () => { clearInterval(respaldo); D.cliente.removeChannel(canal); };
  };

  // ----------------------------------------------------- simulacion (demo)
  // Dos celulares imaginarios: uno camina por la planta (recorrido) y otro mide puntos fijos en interior mina.
  function iniciarSimulacion(cb) {
    D._alAuditoria = cb.onAuditoria || null;
    const R = raiz.SON_DEMO;
    const r = R.azar((Date.now() & 0xffff) + 7);
    const P = Object.fromEntries(R.PUNTOS.map((p) => [p.p, p]));
    let idEv = 1e6;
    const ahoraIso = () => new Date().toISOString();
    const metros = (a, b) => { const dy = (a[0] - b[0]) * 110574, dx = (a[1] - b[1]) * 111320 * Math.cos((a[0] * Math.PI) / 180); return Math.hypot(dx, dy); };
    const nivelEn = (ll, puntos) => {
      // suma energetica de las fuentes cercanas con atenuacion geometrica de 6 dB por duplicar la distancia
      let e = 0;
      puntos.forEach((p) => { const d = Math.max(8, metros(ll, R.latLonDe(p))); e += Math.pow(10, (p.base - 20 * Math.log10(d / 8)) / 10); });
      return 10 * Math.log10(e + Math.pow(10, 5.2));
    };
    const evento = (tipo, c, extra) => cb.onEvento({ id: ++idEv, creado: ahoraIso(), tipo, dispositivo_id: c.id, dispositivo: c.nombre, evaluador: c.evaluador,
      proyecto: c.proyecto, punto: c.punto, modo: c.modo, ambito: c.ambito, latitud: c.ll[0], longitud: c.ll[1], ...extra });

    function guardar(c, leqs, dur) {
      const leq = 10 * Math.log10(leqs.reduce((s, x) => s + Math.pow(10, x / 10), 0) / leqs.length);
      const uuid = "demo-vivo-" + Date.now().toString(16) + c.id;
      const fila = {
        uuid, proyecto: c.proyecto, proyecto_id: 1, modo: c.modo, recorrido_id: c.modo === "RECORRIDO" ? "demo-rec" : "", secuencia: c.seq, inicio_ms: Date.now() - dur * 1000,
        ambito: c.ambito, punto: c.punto, labor: "", fuente_ruido: c.fuente, este: 392000 + (c.ll[1] - R.latLonDe(R.PUNTOS[0])[1]) * 107000, norte: 8248000 + (c.ll[0] - R.latLonDe(R.PUNTOS[0])[0]) * 110574,
        cota: c.ambito === "INTERIOR" ? 4300 : 4312, tipo_cota: "msnm", zona_utm: "19S", latitud: c.ll[0], longitud: c.ll[1], origen_posicion: c.ambito === "INTERIOR" ? "PUNTO DE CONTROL" : "GPS",
        precision_m: c.ambito === "INTERIOR" ? null : 4, duracion_s: dur, leq_dba: +leq.toFixed(1), lmax_dba: +(Math.max(...leqs) + 2).toFixed(1), lmin_dba: +(Math.min(...leqs) - 1).toFixed(1),
        l10_dba: +(leq + 2).toFixed(1), l50_dba: +(leq - 0.4).toFixed(1), l90_dba: +(leq - 2.8).toFixed(1),
        zona_eca: "INDUSTRIAL", limite_ocupacional_dba: 85, horas_exposicion: 8, offset_cal_db: 108.4, calibrado: true, saturacion_pct: 0, fuente_audio: "UNPROCESSED",
        evaluador: c.evaluador, observacion: "", serie_1s: leqs.map((x) => x.toFixed(1)).join("|"), fotos: ["demo/" + uuid + ".jpg"], foto_sellada: true,
      };
      D._demo.unshift(fila);
      cb.onMedicion(fila);
      evento("MEDICION", c, { nivel_dba: fila.leq_dba, medicion_uuid: uuid, detalle: "Medición guardada · " + dur + " s" });
      if (fila.leq_dba >= 85) evento("ALERTA_OCUPACIONAL", c, { nivel_dba: fila.leq_dba, medicion_uuid: uuid, detalle: "Leq igual o mayor al límite ocupacional de 85 dB(A)" });
    }

    // Celular 1: recorrido por la planta, guarda un tramo cada 20 s
    const ruta = ["P-02 Planta chancado", "P-04 Compresora", "P-06 Taller", "P-02 Planta chancado"].map((n) => R.latLonDe(P[n]));
    const fuentesPlanta = ["P-02 Planta chancado", "P-04 Compresora", "P-06 Taller"].map((n) => P[n]);
    const c1 = { id: "demo-cel-1", nombre: "Celular 1 · Samsung A54", evaluador: "Evaluador A (demo)", proyecto: "DEMO · Planta y talleres", modo: "RECORRIDO",
      ambito: "SUPERFICIE", punto: "Recorrido planta", fuente: "Varias", ll: ruta[0].slice(), tramo: 0, seq: 0, t: 0, fase: "descanso", leqs: [], todos: [], dist: 0 };
    // Celular 2: puntos fijos en interior mina, 40 s por punto
    const interior = ["I-01 Galería 4300", "I-02 Frente de perforación", "I-03 Cruce", "I-04 Chimenea"];
    const c2 = { id: "demo-cel-2", nombre: "Celular 2 · Motorola G84", evaluador: "Evaluador B (demo)", proyecto: "DEMO · Interior mina Nv 4300", modo: "PUNTUAL",
      ambito: "INTERIOR", punto: interior[0], fuente: "", ll: R.latLonDe(P[interior[0]]), i: 0, seq: 0, t: 0, fase: "descanso", leqs: [], nivel: 80 };

    const vivoDe = (c, nivel, extra) => ({ id: c.id, dispositivo: c.nombre, evaluador: c.evaluador, proyecto: c.proyecto, punto: c.punto, modo: c.modo, ambito: c.ambito,
      nivel_dba: nivel, latitud: c.ll[0], longitud: c.ll[1], precision_m: c.ambito === "INTERIOR" ? null : 4, ts: Date.now(), actualizado: ahoraIso(), calibrado: true, ...extra });

    cb.onEstado("Demostración · simulación en vivo", true);
    const id = setInterval(() => {
      // ---- celular 1 (recorrido)
      c1.t += 2;
      if (c1.fase === "descanso" && c1.t >= 6) {
        c1.fase = "midiendo"; c1.t = 0; c1.leqs = []; c1.todos = []; c1.tramo = 0; c1.dist = 0;
        evento("INICIO", c1, { nivel_dba: null, detalle: "Empezó a medir" });
      }
      if (c1.fase === "midiendo") {
        // avanza 2.6 m cada 2 s por la ruta
        let avance = 2.6, k = c1.segmento || 0;
        while (avance > 0 && k < ruta.length - 1) {
          const dest = ruta[k + 1], d = metros(c1.ll, dest);
          if (d <= avance) { c1.ll = dest.slice(); avance -= d; k++; }
          else { const f = avance / d; c1.ll = [c1.ll[0] + (dest[0] - c1.ll[0]) * f, c1.ll[1] + (dest[1] - c1.ll[1]) * f]; avance = 0; }
        }
        c1.segmento = k >= ruta.length - 1 ? 0 : k;
        c1.dist += 2.6;
        const nivel = nivelEn(c1.ll, fuentesPlanta) + R.normal(r) * 1.5;
        c1.leqs.push(nivel); c1.todos.push(nivel);
        const leqP = 10 * Math.log10(c1.todos.reduce((s, x) => s + Math.pow(10, x / 10), 0) / c1.todos.length);
        cb.onVivo(vivoDe(c1, nivel, { midiendo: true, leq_parcial: leqP, lmax_parcial: Math.max(...c1.todos), transcurrido_s: c1.t, objetivo_s: 0, tramos: c1.tramo, inicio_ms: Date.now() - c1.t * 1000 }));
        if (c1.t % 20 === 0) { c1.tramo++; c1.seq++; guardar(c1, c1.leqs, 20); c1.leqs = []; }
        if (c1.t >= 120) {
          c1.fase = "descanso"; c1.t = 0;
          cb.onVivo(vivoDe(c1, nivel, { midiendo: false, leq_parcial: leqP }));
          evento("FIN", c1, { nivel_dba: +leqP.toFixed(1), detalle: "Terminó de medir" });
        }
      }
      // ---- celular 2 (puntos fijos)
      c2.t += 2;
      if (c2.fase === "descanso" && c2.t >= 8) {
        c2.fase = "midiendo"; c2.t = 0; c2.leqs = []; c2.seq++;
        c2.i = (c2.i + 1) % interior.length; c2.punto = interior[c2.i]; c2.ll = R.latLonDe(P[c2.punto]); c2.nivel = P[c2.punto].base;
        evento("INICIO", c2, { nivel_dba: null, detalle: "Empezó a medir" });
      }
      if (c2.fase === "midiendo") {
        const base = P[c2.punto].base;
        c2.nivel = Math.max(45, base + (c2.nivel - base) * 0.6 + R.normal(r) * 2.5);
        c2.leqs.push(c2.nivel);
        const leqP = 10 * Math.log10(c2.leqs.reduce((s, x) => s + Math.pow(10, x / 10), 0) / c2.leqs.length);
        cb.onVivo(vivoDe(c2, c2.nivel, { midiendo: true, leq_parcial: leqP, lmax_parcial: Math.max(...c2.leqs), transcurrido_s: c2.t, objetivo_s: 40, tramos: 0, inicio_ms: Date.now() - c2.t * 1000 }));
        if (c2.t >= 40) {
          c2.fase = "descanso"; c2.t = 0;
          cb.onVivo(vivoDe(c2, c2.nivel, { midiendo: false, leq_parcial: leqP }));
          guardar(c2, c2.leqs, 40);
          evento("FIN", c2, { nivel_dba: +leqP.toFixed(1), detalle: "Terminó de medir" });
        }
      }
    }, 2000);
    return () => clearInterval(id);
  }

  // ------------------------------------------------------------ alertas del administrador
  // Quienes deberian recibir una alerta: los celulares y lectores aprobados (todos, de un proyecto o una persona).
  D.destinatariosAlerta = function (a, usuarios) {
    const base = (usuarios || []).filter((u) => u.rol === "celular" || u.rol === "lector");
    if (a.destino_tipo === "PERSONA") return (usuarios || []).filter((u) => u.user_id === a.destino_usuario);
    if (a.destino_tipo === "PROYECTO") return base.filter((u) => (u.proyectos || []).includes(a.destino_proyecto));
    return base;
  };

  const oyentesAlertas = new Set();
  let canalAlertas = null;
  const emitirAlertas = (tipo, fila) => oyentesAlertas.forEach((f) => { try { f(tipo, fila); } catch (e) { console.error(e); } });
  D._alertasDemo = []; D._lecturasDemo = [];

  D.enviarAlerta = async function (a) {
    if (!enNube) {
      const ahora = Date.now(), id = "demo-al-" + ahora.toString(36);
      const usuarios = await D.usuarios();
      const persona = a.tipo === "PERSONA" ? usuarios.find((u) => u.user_id === a.usuario) : null;
      const fila = { id, creado: new Date(ahora).toISOString(), vence: new Date(ahora + (a.horas || 12) * 3600000).toISOString(), titulo: a.titulo, mensaje: a.mensaje,
        nivel: a.nivel, destino_tipo: a.tipo, destino_proyecto: a.tipo === "PROYECTO" ? a.proyecto : null, destino_usuario: a.tipo === "PERSONA" ? a.usuario : null,
        destino_email: persona ? persona.email : null, creada_por: null, creada_por_email: "demostración" };
      D._alertasDemo.unshift(fila);
      auditarDemo("ALERTA_ENVIADA", persona ? persona.email : a.proyecto || "TODOS", { alerta: id, titulo: a.titulo, nivel: a.nivel, destino: a.tipo });
      emitirAlertas("alerta", fila);
      // simulacion: cada destinatario recibe y la mayoria la lee unos segundos despues
      D.destinatariosAlerta(fila, usuarios).forEach((u, i) => {
        const ponerLectura = (extra) => {
          const l = { alerta_id: id, usuario_id: u.user_id, usuario_email: u.email, dispositivo: "Celular demo", recibida: true, recibido_en: new Date().toISOString(), leida: false, leido_en: null, ...extra };
          const k = D._lecturasDemo.findIndex((x) => x.alerta_id === id && x.usuario_id === u.user_id);
          if (k >= 0) D._lecturasDemo[k] = { ...D._lecturasDemo[k], ...l, recibido_en: D._lecturasDemo[k].recibido_en }; else D._lecturasDemo.push(l);
          emitirAlertas("lectura", D._lecturasDemo.find((x) => x.alerta_id === id && x.usuario_id === u.user_id));
        };
        setTimeout(() => ponerLectura({}), 1200 + i * 700);
        if (i % 3 !== 2) setTimeout(() => ponerLectura({ leida: true, leido_en: new Date().toISOString() }), 4500 + i * 1700);
      });
      return id;
    }
    return exigir(await D.cliente.rpc("enviar_alerta", { p_titulo: a.titulo, p_mensaje: a.mensaje, p_nivel: a.nivel, p_tipo: a.tipo,
      p_proyecto: a.proyecto || null, p_usuario: a.usuario || null, p_horas: a.horas || 12 }));
  };

  D.alertas = async function () {
    if (!enNube) return { alertas: D._alertasDemo.slice(), lecturas: D._lecturasDemo.slice() };
    const [al, le] = await Promise.all([
      D.cliente.from("alertas").select("*").order("creado", { ascending: false }).limit(50),
      D.cliente.from("alertas_lecturas").select("*").order("recibido_en", { ascending: false }).limit(2000),
    ]);
    return { alertas: exigir(al), lecturas: exigir(le) };
  };

  /** fn(tipo, fila): tipo "alerta" (alertas) o "lectura" (alertas_lecturas). El canal solo existe mientras haya quien escuche. */
  D.escucharAlertas = function (fn) {
    oyentesAlertas.add(fn);
    if (enNube && !canalAlertas) {
      canalAlertas = D.cliente.channel("sonomin-alertas-" + Math.random().toString(36).slice(2))
        .on("postgres_changes", { event: "*", schema: "public", table: "alertas" }, (p) => p.new && p.new.id && emitirAlertas("alerta", p.new))
        .on("postgres_changes", { event: "*", schema: "public", table: "alertas_lecturas" }, (p) => p.new && p.new.alerta_id && emitirAlertas("lectura", p.new))
        .subscribe();
    }
    return () => {
      oyentesAlertas.delete(fn);
      if (!oyentesAlertas.size && canalAlertas) { D.cliente.removeChannel(canalAlertas); canalAlertas = null; }
    };
  };

  D.enNube = enNube;
  raiz.SON_DATOS = D;
})(window);
