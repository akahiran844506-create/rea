package com.rea

import android.app.Application
import android.graphics.Bitmap
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.rea.agent.data.AgentDataStoreFactory
import com.rea.agent.data.AgentPreferencesRepository
import com.rea.agent.data.ChatHistoryRepository
import com.rea.agent.network.ConnectionVerifier
import com.rea.agent.network.FallbackChatOrchestrator
import com.rea.agent.network.OkHttpStreamingChatClient
import com.rea.agent.network.StreamingChatClient
import com.rea.agent.search.HttpWebSearchClient
import com.rea.agent.search.WebSearchGateway
import com.rea.agent.security.AndroidKeystoreAeadCipher
import com.rea.agent.security.SecureApiKeyVault
import com.rea.agent.tools.AgentToolExecutor
import com.rea.agent.tools.AgentTurnRunner
import com.rea.performance.DeviceMemoryProfileResolver
import com.rea.performance.LowRamPreference
import com.rea.performance.MemoryBudget
import com.rea.stream.data.StreamTubePreferencesStore
import com.rea.stream.data.StreamTubeRepository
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

    val streamingHttpClient: OkHttpClient by lazy {
        sharedHttpClient.newBuilder()
            .readTimeout(90, TimeUnit.SECONDS)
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

    val chatHistoryRepository: ChatHistoryRepository by lazy {
        ChatHistoryRepository(
            dataStore = AgentDataStoreFactory.createPreferencesStore(this, "agent_chat_history.preferences_pb"),
        )
    }

    val streamTubePreferencesStore: StreamTubePreferencesStore by lazy {
        StreamTubePreferencesStore(
            AgentDataStoreFactory.createPreferencesStore(this, "streamtube_state.preferences_pb"),
        )
    }

    val streamTubeRepository: StreamTubeRepository by lazy {
        StreamTubeRepository(streamTubePreferencesStore)
    }

    val connectionVerifier: ConnectionVerifier by lazy {
        ConnectionVerifier(
            httpClient = sharedHttpClient,
            keyVault = apiKeyVault,
        )
    }

    val webSearchClient: WebSearchGateway by lazy {
        HttpWebSearchClient(
            httpClient = sharedHttpClient,
            keyVault = apiKeyVault,
        )
    }

    val streamingChatClient: StreamingChatClient by lazy {
        OkHttpStreamingChatClient(streamingHttpClient)
    }

    val fallbackChatOrchestrator: FallbackChatOrchestrator by lazy {
        FallbackChatOrchestrator(
            keyVault = apiKeyVault,
            streamingClient = streamingChatClient,
        )
    }

    val agentToolExecutor: AgentToolExecutor by lazy {
        AgentToolExecutor(
            webSearchGateway = webSearchClient,
            streamTubeRepository = streamTubeRepository,
            resolveMemoryBudget = ::currentMemoryBudget,
        )
    }

    val agentTurnRunner: AgentTurnRunner by lazy {
        AgentTurnRunner(
            orchestrator = fallbackChatOrchestrator,
            webSearchGateway = webSearchClient,
            toolExecutor = agentToolExecutor,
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
