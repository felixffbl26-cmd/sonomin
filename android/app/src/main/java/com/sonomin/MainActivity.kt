package com.sonomin

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.ViewModelProvider

class MainActivity : ComponentActivity() {
    // El ViewModel pertenece a la aplicacion (SonominApp), no a esta pantalla: la medicion en segundo plano
    // sigue aunque Android cierre la pantalla, y al volver a abrirla se retoma la misma sesion.
    private val vm: MainViewModel by lazy {
        ViewModelProvider(
            application as SonominApp,
            ViewModelProvider.AndroidViewModelFactory.getInstance(application)
        )[MainViewModel::class.java]
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // La pantalla no se apaga durante una medición en campo (la persona puede apagarla a mano: con el
        // servicio en segundo plano la medición continúa).
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            TemaSonomin {
                AppPrincipal(vm)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        vm.fijarVisible(true)
    }

    override fun onStop() {
        vm.fijarVisible(false)
        super.onStop()
    }
}
