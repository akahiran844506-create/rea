package com.rea

import android.app.Application
import android.graphics.Bitmap
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.rea.agent.data.AgentDataStoreFactory
import com.rea.agent.data.AgentPreferencesRepository
import com.rea.agent.network.ConnectionVerifier
import com.rea.agent.security.AndroidKeystoreAeadCipher
import com.rea.agent.security.SecureApiKeyVault
import com.rea.performance.DeviceMemoryProfileResolver
import com.rea.performance.LowRamPreference
import com.rea.performance.MemoryBudget
import com.rea.stream.data.StreamTubePreferencesStore
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

class ReaApplication : Application(), ImageLoaderFactory {

    val sharedHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    val agentPreferencesRepository: AgentPreferencesRepository by lazy {
        AgentPreferencesRepository(
            AgentDataStoreFactory.createPreferencesStore(this, "agent_preferences.preferences_pb"),
        )
    }

    val apiKeyVault: SecureApiKeyVault by lazy {
        SecureApiKeyVault(
            dataStore = AgentDataStoreFactory.createPreferencesStore(this, "agent_secrets.preferences_pb"),
            cipher = AndroidKeystoreAeadCipher(),
        )
    }

    val streamTubePreferencesStore: StreamTubePreferencesStore by lazy {
        StreamTubePreferencesStore(
            AgentDataStoreFactory.createPreferencesStore(this, "streamtube_state.preferences_pb"),
        )
    }

    val connectionVerifier: ConnectionVerifier by lazy {
        ConnectionVerifier(
            httpClient = sharedHttpClient,
            keyVault = apiKeyVault,
        )
    }

    fun currentMemoryBudget(override: LowRamPreference = LowRamPreference.AUTO): MemoryBudget =
        DeviceMemoryProfileResolver.inspectDevice(this, override)

    override fun newImageLoader(): ImageLoader {
        val budget = currentMemoryBudget(LowRamPreference.AUTO)
        return ImageLoader.Builder(this)
            .okHttpClient(sharedHttpClient)
            .allowRgb565(budget.preferRgb565)
            .bitmapConfig(if (budget.preferRgb565) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(budget.coilMemoryCachePercent)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(budget.coilDiskCacheBytes)
                    .build()
            }
            .crossfade(false)
            .build()
    }
}
