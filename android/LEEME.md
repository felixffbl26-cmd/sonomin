# SONOMIN v2 · App Android de monitoreo de ruido en minería

Desarrollo: **Felix Fernando Bautista Layme** · Facultad de Ingeniería de Minas – UNA Puno
Asesor: **Ing. Lesmes Gabriel Calsina Paricahua**

Kotlin + Jetpack Compose, con el mismo estilo visual de AERO FILEX. Versiones: Gradle 8.5, AGP 8.2.2, Kotlin 1.9.22, Compose BOM 2024.02, Room 2.6.1 y CameraX 1.3.1 (esta última se descarga la primera vez).

## Cambios v5

> **Antes de instalar esta versión, aplique el esquema v5 en Supabase.** La app ahora envía dos columnas nuevas en `mediciones` (`estacion text` y `foto_sellada boolean`); si la tabla no las tiene, Supabase rechaza la fila, la medición queda en cola en el celular (no se pierde) y la app avisa que falta el esquema v5. Una vez aplicado, la cola se envía sola.

1. **Sello de la foto robusto.** El rótulo de datos ya no se pierde en celulares de 48–108 MP (Xiaomi, Redmi, Poco y otros): la foto se lee reducida (lado largo ≤ 2000 px) para no agotar la memoria, se endereza según la orientación EXIF, se guarda a 1600 px y JPEG 85 en un archivo temporal que luego reemplaza a la original. La letra se calcula sobre el lado corto, así que el rótulo se lee igual en vertical, y las líneas largas se parten. Si el primer intento falla se reintenta a 1200 px. Si aun así no se puede, la foto se conserva sin rótulo y la app lo avisa.
2. **Nuevos datos de cada medición:** `estacion` (el punto tal como lo escribió el operador, sin el sufijo -T001/-M001/-H01 que agregan recorrido, monitoreo y jornada) y `foto_sellada` (sí / no / vacío si no hay foto). Se guardan en el celular (base de datos v3, migración sin borrar nada: la cola pendiente se conserva), se envían a la nube y salen en el CSV.
3. **Mapa de ruido con zoom y lista.** En Análisis › Mapa: pellizque para acercar (hasta 8×) y arrastre para mover; botón **Reajustar**. Los nombres que se encimarían ya no se dibujan (los puntos sí, siempre). Debajo, la lista de estaciones de mayor a menor Leq (los tramos de un recorrido se agrupan con su número de puntos); al tocar una, el mapa se centra, se acerca y la resalta.
4. Créditos: Desarrollo: Felix Fernando Bautista Layme · Asesor: Ing. Lesmes Gabriel Calsina Paricahua.

## Novedades de la versión 2

1. **Proyectos.** Cada campaña de monitoreo es un proyecto aparte y todo se filtra por él: registros, análisis, exportación e informes.
2. **Foto automática con sello de datos.** En cada medición la app toma una foto sin que usted haga nada y le imprime encima proyecto, punto, Leq, Lmax, coordenadas, cota, fecha y evaluador. Esa foto es la evidencia del monitoreo.
3. **Envío en tiempo real.** Cada medición viaja al servidor apenas termina y, mientras mide, el nivel se envía cada 2 segundos. Si no hay señal, queda en cola y se reintenta sola cada 45 segundos. Nada se pierde.
4. **Cuatro formas de medir**, elegibles con un toque:
   - **Punto fijo:** una medición de la duración elegida.
   - **Recorrido:** camine con el celular; guarda un tramo cada 10–60 s con su coordenada y su foto, y suma la distancia.
   - **Jornada (dosimetría):** mide horas seguidas, guarda un bloque cada 15 min y acumula la dosis del trabajador.
   - **Monitoreo:** repite la medición cada 5–60 min en el mismo punto, sin que nadie esté presente.
5. **Más fácil de usar.** Pantalla de medición con un solo botón grande, nombre de punto automático (P-01, P-02…), cuatro indicadores de estado (micrófono, GPS, foto, servidor) y todo lo demás dentro de "Opciones". Las pestañas ahora son: Proyecto · Medir · Datos · Análisis · Más.

## Compilar

1. Android Studio: **File › Open** y elija esta carpeta.
2. Espere el *Gradle Sync* (la primera vez baja CameraX).
3. **Run ▶** con el celular conectado, o **Build › Build APK(s)** para el archivo que se comparte. La versión release se firma con la clave de depuración, así que se instala en cualquier Android 8.0 o superior.

## Base normativa (contraste la tabla del Anexo 12 con el PDF oficial antes de presentar)

- **Ocupacional — D.S. 024-2016-EM, Anexo 12 "Nivel de ruido"** (escala de ponderación A):
  82 dB(A) → 16 h · 83 → 12 h · 85 → 8 h · 88 → 4 h · 91 → 1.5 h · 94 → 1 h · 97 → 30 min · 100 → 15 min.
  La app interpola entre filas y, por encima de 100 dB(A), extrapola con la tasa de 3 dB y lo advierte.
- **Dosis — Guía N° 1 del mismo reglamento:** D = Σ (C / T) × 100 %, donde C es el tiempo real de exposición y T el tiempo permitido. Nivel equivalente de 8 horas = 85 + 10·log10(D/100).
- **Ambiental — D.S. 085-2003-PCM, Anexo 1 (ECA ruido, LAeqT):** industrial 80/70, comercial 70/60, residencial 60/50, protección especial 50/40 dB(A). Diurno 07:01–22:00, nocturno 22:01–07:00.
- Ponderación A según IEC 61672-1, respuesta Fast de 125 ms.

## Antes de medir en campo

- **Calibre el celular** en Más › Calibración, contra un sonómetro. Sin eso, cada medición sale marcada como "sin calibrar" y no sirve para sustentar ante la DREM.
- **Saturación:** muchos celulares se saturan sobre 95–100 dB. Cuando la app avisa "SATURACIÓN", el nivel real es mayor.
- **Interior mina:** registre primero las estaciones en Más › Puntos de control, con las coordenadas de topografía. Bajo tierra no hay GPS.
- **Cota:** en Android 14 o superior la app convierte la altura del GPS a msnm; en versiones anteriores ingrese la ondulación geoidal en Más › Perfil o use la cota de topografía.

## Archivos del código (paquete `com.sonomin`)

| Archivo | Contenido |
|---|---|
| `Acustica.kt` | Filtro de ponderación A, Anexo 12, dosis, ECA |
| `Utm.kt` | Geográficas WGS84 → UTM (contrastado con PROJ) |
| `Sensores.kt` | Micrófono (AudioRecord) y GPS |
| `Camara.kt` | Foto automática con sello de datos |
| `Envio.kt` | Cliente del servidor local (opcional) y armado del JSON de la medición |
| `Nube.kt` | Cliente de Supabase: login, mediciones, fotos y nivel en vivo |
| `Datos.kt` | Room (proyectos, mediciones, puntos) y ajustes |
| `MainViewModel.kt` | Los cuatro modos de medición, fotos, envío y cola |
| `Analisis.kt` | Estadística, IDW, validación cruzada, dosis |
| `Exportador.kt` | CSV, informe PDF con anexo fotográfico |
| `Pantalla*.kt`, `AppPrincipal.kt`, `Tema.kt`, `Componentes.kt` | Interfaz |

## Enviar a la nube (Supabase) y verlo por internet

Si en **Más › Nube y tiempo real** llena los cuatro datos, el celular envía a Supabase en lugar del servidor local, y el tablero web (carpeta `SONOMIN_nube`) muestra todo a quien tenga el enlace y una cuenta.

1. **URL del proyecto** y **clave anon public**: en Supabase, Project Settings › API. La clave anon es pública por diseño; nunca ponga aquí la clave `service_role`.
2. **Correo y contraseña**: un usuario creado en Authentication › Users y registrado con rol `celular` en la tabla `perfiles` (último paso de `esquema.sql`).
3. Pulse **Probar conexión**. Los mensajes dicen qué falta: credenciales, rol insuficiente, esquema sin ejecutar o sin red.

Cómo se comporta:

- Cada medición se entrega **primero con sus fotos y después la fila**; solo se marca como enviada si todo subió. Si falta algo, queda en cola y se reintenta sin duplicar (la fila se identifica por su `uuid` y las fotos se sobrescriben).
- Mientras mide, el nivel se envía cada 2 s. Al terminar o cancelar se envía un último aviso "ya no estoy midiendo".
- Si la sesión caduca o el servidor responde 401, la app vuelve a iniciar sesión sola y reintenta una vez.
- La contraseña se guarda en el celular (DataStore, no cifrada) y nunca se escribe en el registro del sistema. Use un usuario que solo tenga el rol `celular`.
- Contrato exacto de las llamadas: `SONOMIN_nube/CONTRATO.md`.

Este código no se pudo compilar en el entorno donde se escribió (sin acceso a Google/Maven). Si Android Studio marca algún error al abrirlo, es el primer lugar donde mirar: `Nube.kt` y los cambios en `MainViewModel.kt` y `PantallaMas.kt`.
