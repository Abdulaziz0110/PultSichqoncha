package uz.pult.sichqoncha

import android.app.Application

open class PultApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = create()
        container.problems.watchCrashes()
    }

    protected open fun create(): AppContainer = AppContainer(this)
}
