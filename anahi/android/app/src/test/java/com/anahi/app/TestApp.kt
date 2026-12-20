package com.anahi.app

/** App de pruebas: base de datos en memoria y sin WorkManager. */
class TestApp : AnahiApp() {
    override val dbName: String? = null
    override val backgroundWork = false
}
