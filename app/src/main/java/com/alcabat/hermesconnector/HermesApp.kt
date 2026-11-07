package com.alcabat.hermesconnector

import android.app.Application
import com.alcabat.hermesconnector.data.ConversationRepository
import com.alcabat.hermesconnector.data.ProfileRepository
import com.alcabat.hermesconnector.net.HermesClient
import com.alcabat.hermesconnector.vpn.WireGuardManager

class HermesApp : Application() {
    lateinit var profiles: ProfileRepository
        private set
    lateinit var conversations: ConversationRepository
        private set
    lateinit var wireGuard: WireGuardManager
        private set
    val client: HermesClient by lazy { HermesClient() }

    override fun onCreate() {
        super.onCreate()
        profiles = ProfileRepository(this)
        conversations = ConversationRepository(this)
        wireGuard = WireGuardManager(this)
    }
}
