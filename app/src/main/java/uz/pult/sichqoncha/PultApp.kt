package uz.pult.sichqoncha

import android.app.Application

class PultApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.problems.watchCrashes()
    }
}
