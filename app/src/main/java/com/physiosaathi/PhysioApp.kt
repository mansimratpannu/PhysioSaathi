package com.physiosaathi

import android.app.Application

/**
 * The Application class is created once, before any screen.
 * It owns the [AppContainer], which builds and holds our repositories
 * (this is "manual dependency injection": no Hilt, just one plain object).
 */
class PhysioApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
