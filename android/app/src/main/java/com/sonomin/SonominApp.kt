package com.sonomin

import android.app.Application
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner

/**
 * El MainViewModel vive con el proceso y no con la pantalla: si el sistema o la persona cierran la pantalla
 * mientras el servicio en segundo plano está activo, la medición y el envío siguen y al volver a abrir la app
 * se encuentra la sesión en curso.
 */
class SonominApp : Application(), ViewModelStoreOwner {
    override val viewModelStore: ViewModelStore = ViewModelStore()
}
