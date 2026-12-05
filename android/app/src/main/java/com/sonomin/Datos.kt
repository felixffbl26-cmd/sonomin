package com.sonomin

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

// ------------------------------------------------------------------ Entidades

enum class ModoMedicion(val etiqueta: String, val descripcion: String) {
    PUNTUAL("Punto fijo", "Una medicion en un punto, con duracion fija"),
    RECORRIDO("Recorrido", "Mide mientras camina y guarda un tramo cada cierto tiempo"),
    JORNADA("Jornada", "Dosimetria: mide horas seguidas y acumula la dosis del trabajador"),
    CONTINUO("Monitoreo", "Repite mediciones cada cierto intervalo en el mismo punto");

    companion object {
        fun de(nombre: String?): ModoMedicion = values().firstOrNull { it.name == nombre } ?: PUNTUAL
    }
}

@Entity(tableName = "proyectos")
data class Proyecto(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val nombre: String,
    val unidadMinera: String = "",
    val concesion: String = "",
    val responsable: String = "",
    val zonaEca: String = ZonaEca.INDUSTRIAL.name,
    val notas: String = "",
    val creadoMs: Long = System.currentTimeMillis(),
    val cerrado: Boolean = false
)

@Entity(tableName = "mediciones")
data class Medicion(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uuid: String = java.util.UUID.randomUUID().toString(),
    val proyectoId: Long = 0,
    val proyecto: String = "",
    val modo: String = ModoMedicion.PUNTUAL.name,
    val recorridoId: String = "",
    val secuencia: Int = 0,
    val fotos: String = "",
    val enviado: Boolean = false,
    val inicioMs: Long,
    val duracionS: Double,
    val ambito: String,            // SUPERFICIE | INTERIOR
    val punto: String,
    val labor: String,
    val fuenteRuido: String,
    val este: Double?,
    val norte: Double?,
    val cota: Double?,
    val zonaUtm: String,
    val origenPosicion: String,    // GPS | PUNTO DE CONTROL | MANUAL
    val tipoCota: String,          // msnm | elipsoidal | topografica | manual
    val precisionM: Double?,
    val latitud: Double?,
    val longitud: Double?,
    val leq: Double,
    val lmax: Double,
    val lmin: Double,
    val l10: Double,
    val l50: Double,
    val l90: Double,
    val offsetCal: Double,
    val calibrado: Boolean,
    val bloquesSaturados: Int,
    val bloquesTotales: Int,
    val fuenteAudio: String,
    val zonaEca: String,
    val horasExposicion: Double,
    val evaluador: String,
    val observacion: String,
    val serie: String,             // niveles de 1 s separados por '|'
    // v5 (base de datos v3): estacion = nombre base del punto escrito por el operador, sin el sufijo
    // -T001 / -M001 / -H01 que se agrega en recorrido, monitoreo y jornada.
    @ColumnInfo(defaultValue = "''")
    val estacion: String = "",
    // true = la foto lleva el rotulo de datos; false = se guardo sin rotulo; null = sin foto (o medicion antigua)
    val fotoSellada: Boolean? = null,
    // v6 (base de datos v4): FIJO = celular fijo con el micrófono libre; CUERPO = en el bolsillo o el cuerpo (nivel subestimado)
    @ColumnInfo(defaultValue = "'FIJO'")
    val posicionCelular: String = "FIJO",
    // v7 (base de datos v5): espectro por tercios de octava (28 valores dB separados por '|'), huella SHA-256
    // de integridad y ruta local del clip de audio (solo si la persona lo activó y se superó el límite)
    @ColumnInfo(defaultValue = "''")
    val espectro: String = "",
    @ColumnInfo(defaultValue = "''")
    val huella: String = "",
    @ColumnInfo(defaultValue = "''")
    val audioClip: String = ""
) {
    fun fotosLista(): List<String> = if (fotos.isBlank()) emptyList() else fotos.split('|').filter { it.isNotBlank() }

    fun serieLista(): List<Double> =
        if (serie.isBlank()) emptyList() else serie.split('|').mapNotNull { it.toDoubleOrNull() }

    val saturacionPct: Double get() = if (bloquesTotales == 0) 0.0 else 100.0 * bloquesSaturados / bloquesTotales

    /** Estacion base; en filas antiguas sin el dato se deduce del punto quitando el sufijo de secuencia. */
    val estacionBase: String
        get() = estacion.ifBlank { if (modo == ModoMedicion.PUNTUAL.name) punto.trim() else estacionDe(punto) }
}

@Entity(tableName = "puntos")
data class PuntoControl(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val nombre: String,
    val labor: String,
    val ambito: String,
    val este: Double,
    val norte: Double,
    val cota: Double,
    val zonaEca: String,
    val descripcion: String,
    val proyectoId: Long = 0
)

// ------------------------------------------------------------------ DAO

@Dao
interface ProyectoDao {
    @Query("SELECT * FROM proyectos ORDER BY cerrado, creadoMs DESC")
    fun todos(): Flow<List<Proyecto>>

    @Insert
    suspend fun insertar(p: Proyecto): Long

    @Update
    suspend fun actualizar(p: Proyecto)

    @Delete
    suspend fun eliminar(p: Proyecto)

    @Query("SELECT * FROM proyectos WHERE id = :id")
    suspend fun porId(id: Long): Proyecto?
}

@Dao
interface MedicionDao {
    @Query("SELECT * FROM mediciones ORDER BY inicioMs DESC")
    fun todas(): Flow<List<Medicion>>

    @Insert
    suspend fun insertar(m: Medicion): Long

    @Update
    suspend fun actualizar(m: Medicion)

    @Delete
    suspend fun eliminar(m: Medicion)

    @Query("DELETE FROM mediciones")
    suspend fun eliminarTodas()

    @Query("SELECT * FROM mediciones WHERE enviado = 0 ORDER BY inicioMs")
    suspend fun pendientes(): List<Medicion>

    @Query("UPDATE mediciones SET enviado = 1 WHERE id = :id")
    suspend fun marcarEnviada(id: Long)

    @Query("SELECT COUNT(*) FROM mediciones WHERE proyectoId = :proyectoId")
    suspend fun cuentaProyecto(proyectoId: Long): Int
}

@Dao
interface PuntoDao {
    @Query("SELECT * FROM puntos ORDER BY nombre COLLATE NOCASE")
    fun todos(): Flow<List<PuntoControl>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertar(p: PuntoControl): Long

    @Insert
    suspend fun insertarVarios(p: List<PuntoControl>)

    @Delete
    suspend fun eliminar(p: PuntoControl)
}

@Database(entities = [Medicion::class, PuntoControl::class, Proyecto::class], version = 5, exportSchema = false)
abstract class BaseDatos : RoomDatabase() {
    abstract fun mediciones(): MedicionDao
    abstract fun puntos(): PuntoDao
    abstract fun proyectos(): ProyectoDao

    companion object {
        @Volatile private var instancia: BaseDatos? = null

        /**
         * v2 -> v3: columnas estacion y fotoSellada en mediciones. No borra nada: las mediciones
         * en cola siguen ahi y se envian igual. La estacion de las filas antiguas se deduce del
         * nombre del punto quitando el sufijo de secuencia; fotoSellada queda NULL (desconocido).
         */
        val MIGRACION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE mediciones ADD COLUMN estacion TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE mediciones ADD COLUMN fotoSellada INTEGER")
                db.execSQL(
                    "UPDATE mediciones SET estacion = CASE " +
                        "WHEN modo = 'RECORRIDO' AND punto GLOB '*-T[0-9][0-9][0-9]' THEN substr(punto, 1, length(punto) - 5) " +
                        "WHEN modo = 'CONTINUO' AND punto GLOB '*-M[0-9][0-9][0-9]' THEN substr(punto, 1, length(punto) - 5) " +
                        "WHEN modo = 'JORNADA' AND punto GLOB '*-H[0-9][0-9]' THEN substr(punto, 1, length(punto) - 4) " +
                        "ELSE trim(punto) END"
                )
            }
        }

        /** v3 -> v4: posición del celular (FIJO / CUERPO) en cada medición. No borra nada. */
        val MIGRACION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE mediciones ADD COLUMN posicionCelular TEXT NOT NULL DEFAULT 'FIJO'")
            }
        }

        /** v4 -> v5: espectro por tercios, huella de integridad y clip de audio. No borra nada. */
        val MIGRACION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE mediciones ADD COLUMN espectro TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE mediciones ADD COLUMN huella TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE mediciones ADD COLUMN audioClip TEXT NOT NULL DEFAULT ''")
            }
        }

        fun obtener(context: Context): BaseDatos = instancia ?: synchronized(this) {
            instancia ?: Room.databaseBuilder(context.applicationContext, BaseDatos::class.java, "sonomin.db")
                .addMigrations(MIGRACION_2_3, MIGRACION_3_4, MIGRACION_4_5)
                // solo para saltos sin migracion escrita (p. ej. v1 -> v3); de v2 a v3 no se pierde nada
                .fallbackToDestructiveMigration()
                .build().also { instancia = it }
        }
    }
}

// ------------------------------------------------------------------ Ajustes (DataStore)

data class Ajustes(
    val evaluador: String = "",
    val cargo: String = "",
    val empresa: String = "",
    val concesion: String = "",
    val offsetCal: Double = 110.0,
    val calibrado: Boolean = false,
    val fechaCalMs: Long = 0L,
    val patron: String = "",
    val correccionGeoidal: Double = 0.0,
    val zonaEcaDefecto: String = ZonaEca.INDUSTRIAL.name,
    val duracionS: Int = 60,
    val proyectoActivo: Long = 0,
    val servidorUrl: String = "",
    val servidorClave: String = "",
    val nubeUrl: String = "",
    val nubeAnonKey: String = "",
    val nubeEmail: String = "",
    val nubePassword: String = "",
    val envioAutomatico: Boolean = true,
    val enviarFotos: Boolean = true,
    val tomarFotos: Boolean = true,
    val intervaloTramoS: Int = 20,
    val intervaloMonitoreoMin: Int = 10,
    val modo: String = ModoMedicion.PUNTUAL.name,
    // segundo plano (v2.1): seguir midiendo con la pantalla apagada, compartir la ubicación y cómo se lleva el celular
    val segundoPlano: Boolean = true,
    val compartirUbicacion: Boolean = false,
    val posicionCelular: String = "FIJO",
    // v2.2: clips de audio con consentimiento (apagado por defecto), respaldo diario y aviso de actualizaciones
    val clipsAudio: Boolean = false,
    val respaldoDiario: Boolean = true,
    val respaldoUltimo: String = "",
    val avisarActualizaciones: Boolean = true
)

private val Context.almacen: DataStore<Preferences> by preferencesDataStore(name = "sonomin_ajustes")

class RepositorioAjustes(private val context: Context) {
    private object K {
        val evaluador = stringPreferencesKey("evaluador")
        val cargo = stringPreferencesKey("cargo")
        val empresa = stringPreferencesKey("empresa")
        val concesion = stringPreferencesKey("concesion")
        val offset = doublePreferencesKey("offset")
        val calibrado = booleanPreferencesKey("calibrado")
        val fechaCal = longPreferencesKey("fecha_cal")
        val patron = stringPreferencesKey("patron")
        val geoide = doublePreferencesKey("geoide")
        val zona = stringPreferencesKey("zona_eca")
        val duracion = intPreferencesKey("duracion")
        val proyecto = longPreferencesKey("proyecto_activo")
        val url = stringPreferencesKey("servidor_url")
        val clave = stringPreferencesKey("servidor_clave")
        val nubeUrl = stringPreferencesKey("nube_url")
        val nubeAnonKey = stringPreferencesKey("nube_anon_key")
        val nubeEmail = stringPreferencesKey("nube_email")
        val nubePassword = stringPreferencesKey("nube_password")
        val envioAuto = booleanPreferencesKey("envio_auto")
        val enviarFotos = booleanPreferencesKey("enviar_fotos")
        val tomarFotos = booleanPreferencesKey("tomar_fotos")
        val tramo = intPreferencesKey("intervalo_tramo")
        val monitoreo = intPreferencesKey("intervalo_monitoreo")
        val modo = stringPreferencesKey("modo")
        val segundoPlano = booleanPreferencesKey("segundo_plano")
        val compartirUbicacion = booleanPreferencesKey("compartir_ubicacion")
        val posicionCelular = stringPreferencesKey("posicion_celular")
        val clipsAudio = booleanPreferencesKey("clips_audio")
        val respaldoDiario = booleanPreferencesKey("respaldo_diario")
        val respaldoUltimo = stringPreferencesKey("respaldo_ultimo")
        val avisarActualizaciones = booleanPreferencesKey("avisar_actualizaciones")
    }

    val flujo: Flow<Ajustes> = context.almacen.data.map { p ->
        val d = Ajustes()
        Ajustes(
            evaluador = p[K.evaluador] ?: d.evaluador,
            cargo = p[K.cargo] ?: d.cargo,
            empresa = p[K.empresa] ?: d.empresa,
            concesion = p[K.concesion] ?: d.concesion,
            offsetCal = p[K.offset] ?: d.offsetCal,
            calibrado = p[K.calibrado] ?: d.calibrado,
            fechaCalMs = p[K.fechaCal] ?: d.fechaCalMs,
            patron = p[K.patron] ?: d.patron,
            correccionGeoidal = p[K.geoide] ?: d.correccionGeoidal,
            zonaEcaDefecto = p[K.zona] ?: d.zonaEcaDefecto,
            duracionS = p[K.duracion] ?: d.duracionS,
            proyectoActivo = p[K.proyecto] ?: d.proyectoActivo,
            servidorUrl = p[K.url] ?: d.servidorUrl,
            servidorClave = p[K.clave] ?: d.servidorClave,
            nubeUrl = p[K.nubeUrl] ?: d.nubeUrl,
            nubeAnonKey = p[K.nubeAnonKey] ?: d.nubeAnonKey,
            nubeEmail = p[K.nubeEmail] ?: d.nubeEmail,
            nubePassword = p[K.nubePassword] ?: d.nubePassword,
            envioAutomatico = p[K.envioAuto] ?: d.envioAutomatico,
            enviarFotos = p[K.enviarFotos] ?: d.enviarFotos,
            tomarFotos = p[K.tomarFotos] ?: d.tomarFotos,
            intervaloTramoS = p[K.tramo] ?: d.intervaloTramoS,
            intervaloMonitoreoMin = p[K.monitoreo] ?: d.intervaloMonitoreoMin,
            modo = p[K.modo] ?: d.modo,
            segundoPlano = p[K.segundoPlano] ?: d.segundoPlano,
            compartirUbicacion = p[K.compartirUbicacion] ?: d.compartirUbicacion,
            posicionCelular = p[K.posicionCelular] ?: d.posicionCelular,
            clipsAudio = p[K.clipsAudio] ?: d.clipsAudio,
            respaldoDiario = p[K.respaldoDiario] ?: d.respaldoDiario,
            respaldoUltimo = p[K.respaldoUltimo] ?: d.respaldoUltimo,
            avisarActualizaciones = p[K.avisarActualizaciones] ?: d.avisarActualizaciones
        )
    }

    suspend fun guardar(a: Ajustes) {
        context.almacen.edit { p ->
            p[K.evaluador] = a.evaluador
            p[K.cargo] = a.cargo
            p[K.empresa] = a.empresa
            p[K.concesion] = a.concesion
            p[K.offset] = a.offsetCal
            p[K.calibrado] = a.calibrado
            p[K.fechaCal] = a.fechaCalMs
            p[K.patron] = a.patron
            p[K.geoide] = a.correccionGeoidal
            p[K.zona] = a.zonaEcaDefecto
            p[K.duracion] = a.duracionS
            p[K.proyecto] = a.proyectoActivo
            p[K.url] = a.servidorUrl
            p[K.clave] = a.servidorClave
            p[K.nubeUrl] = a.nubeUrl
            p[K.nubeAnonKey] = a.nubeAnonKey
            p[K.nubeEmail] = a.nubeEmail
            p[K.nubePassword] = a.nubePassword
            p[K.envioAuto] = a.envioAutomatico
            p[K.enviarFotos] = a.enviarFotos
            p[K.tomarFotos] = a.tomarFotos
            p[K.tramo] = a.intervaloTramoS
            p[K.monitoreo] = a.intervaloMonitoreoMin
            p[K.modo] = a.modo
            p[K.segundoPlano] = a.segundoPlano
            p[K.compartirUbicacion] = a.compartirUbicacion
            p[K.posicionCelular] = a.posicionCelular
            p[K.clipsAudio] = a.clipsAudio
            p[K.respaldoDiario] = a.respaldoDiario
            p[K.respaldoUltimo] = a.respaldoUltimo
            p[K.avisarActualizaciones] = a.avisarActualizaciones
        }
    }
}
