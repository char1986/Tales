package com.family.tales

import android.app.Application
import com.family.tales.data.TalesDatabase
import com.family.tales.data.TalesRepository

class TalesApplication : Application() {
    lateinit var repository: TalesRepository
        private set

    override fun onCreate() {
        super.onCreate()
        val db = TalesDatabase.getInstance(this)
        repository = TalesRepository(this, db)
    }
}
