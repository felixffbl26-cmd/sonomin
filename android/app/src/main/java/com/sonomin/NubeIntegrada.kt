package com.sonomin

/**
 * Conexión a la nube de SONOMIN (Supabase), integrada en la app.
 *
 * La URL y la clave "anon public" son datos públicos por diseño (la misma pareja está en la página web):
 * lo que protege la información son los permisos por fila de la base de datos y la cuenta de cada persona,
 * no el secreto de estas dos líneas. NUNCA ponga aquí la clave "service_role".
 */
object NubeIntegrada {
    const val URL = "https://aequrttaopjfzlpntwlv.supabase.co"
    const val ANON_KEY = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6ImFlcXVydHRhb3BqZnpscG50d2x2Iiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTEwNjA0MDQsImV4cCI6MjEwNjYzNjQwNH0.MhOfLm1j4CwTSolNpR0dh69KTMulHVOKyt9d7N8T_wc"
}
