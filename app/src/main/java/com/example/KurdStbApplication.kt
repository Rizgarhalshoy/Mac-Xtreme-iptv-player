package com.example

import android.app.Application
import com.example.data.local.KurdStbDatabase
import com.example.data.local.PreferencesRepository
import com.example.data.remote.SmartDns
import com.example.data.remote.StalkerPortalClient
import com.example.data.remote.XtreamApiClient
import com.example.data.repository.IptvRepository
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(application: Application) {

    val stalkerCookieJar: com.example.data.remote.StalkerCookieJar by lazy {
        com.example.data.remote.StalkerCookieJar().apply {
            attachContext(application)
            com.example.data.remote.CloudflareWebViewBridge.init(application, this)
        }
    }

    val okHttpClient: OkHttpClient by lazy {
        val dispatcher = okhttp3.Dispatcher().apply {
            maxRequests = 32
            maxRequestsPerHost = 8
        }
        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .dns(SmartDns())
            .cookieJar(stalkerCookieJar)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    val database: KurdStbDatabase by lazy {
        KurdStbDatabase.getInstance(application)
    }

    val preferencesRepository: PreferencesRepository by lazy {
        PreferencesRepository(application)
    }

    val xtreamClient: XtreamApiClient by lazy {
        XtreamApiClient(okHttpClient)
    }

    val stalkerClient: StalkerPortalClient by lazy {
        StalkerPortalClient(okHttpClient)
    }

    val localStreamProxy: com.example.data.remote.LocalStreamProxy by lazy {
        com.example.data.remote.LocalStreamProxy(okHttpClient)
    }

    val iptvRepository: IptvRepository by lazy {
        IptvRepository(
            context = application,
            dao = database.dao(),
            okHttpClient = okHttpClient,
            xtreamClient = xtreamClient,
            stalkerClient = stalkerClient,
        )
    }
}

class KurdStbApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
