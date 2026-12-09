package com.example

import android.app.Application
import com.example.browser.NetCruiserSpeedEngine
import com.example.data.AppDatabase
import com.example.data.BrowserRepository
import com.example.data.NetCruiserPreferences

class NetCruiserApp : Application() {

  lateinit var database: AppDatabase
    private set

  lateinit var repository: BrowserRepository
    private set

  lateinit var speedEngine: NetCruiserSpeedEngine
    private set

  override fun onCreate() {
    super.onCreate()
    database = AppDatabase.getInstance(this)
    repository = BrowserRepository(database, NetCruiserPreferences(this))
    speedEngine = NetCruiserSpeedEngine(this)
    // Start Chromium initialization asynchronously; non-essential subsystems wait for Frame 1.
    speedEngine.warmUpChromiumAsync()
  }
}
