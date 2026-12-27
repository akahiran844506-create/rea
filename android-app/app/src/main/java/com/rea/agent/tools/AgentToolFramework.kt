package com.rea.agent.tools

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.rea.agent.model.AgentPreferences
import com.rea.agent.model.PendingToolApproval
import com.rea.agent.model.SearchSourceCitation
import com.rea.agent.model.ToolRiskLevel
import com.rea.agent.search.WebSearchGateway
import com.rea.agent.search.WebSearchOutcome
import com.rea.performance.LowRamPreference
import com.rea.performance.MemoryBudget
import com.rea.stream.data.SampleVideoCatalog
import com.rea.stream.data.StreamTubeRepository
import com.rea.stream.model.VideoCategory
import com.rea.stream.state.StreamTubeStateReducer
import java.util.Locale

data class ToolCallInvocation(
    val id: String,
    val name: String,
    val argumentsJson: String,
    val thoughtSignature: String? = null,
)

data class ToolExecutionOutcome(
    val resultJson: String,
    val summary: String,
    val succeeded: Boolean,
    val newCitations: List<SearchSourceCitation> = emptyList(),
)

data class AgentToolDefinition(
    val name: String,
    val description: String,
    val riskLevel: ToolRiskLevel,
    val parametersJsonSchema: JsonObject,
)

object AgentToolRegistry {
    const val TOOL_WEB_SEARCH = "web_search"
    const val TOOL_SEARCH_VIDEO_CATALOG = "search_video_catalog"
    const val TOOL_GET_DEVICE_MEMORY = "get_device_memory_profile"
    const val TOOL_SAVE_VIDEO_TO_PLAYLIST = "save_video_to_playlist"
    const val TOOL_TOGGLE_SUBSCRIPTION = "toggle_channel_subscription"

    val definitions: List<AgentToolDefinition> = listOf(
        AgentToolDefinition(
            name = TOOL_WEB_SEARCH,
            description = "Searches the web via the user's configured free search provider and returns grounded snippets and HTTPS citations.",
            riskLevel = ToolRiskLevel.READ_ONLY,
            parametersJsonSchema = schemaObject(
                required = listOf("query"),
                properties = mapOf(
                    "query" to ("string" to "Concise web search query or HTTPS URL."),
                ),
            ),
        ),
        AgentToolDefinition(
            name = TOOL_SEARCH_VIDEO_CATALOG,
            description = "Searches the local StreamTube video and Shorts catalog by title, channel, or category.",
            riskLevel = ToolRiskLevel.READ_ONLY,
            parametersJsonSchema = schemaObject(
                required = listOf("query"),
                properties = mapOf(
                    "query" to ("string" to "Keyword matching video title or channel name."),
                    "category" to ("string" to "Optional category filter: ALL, STREAMS, ANIMATION, TECH, or NATURE."),
                ),
            ),
        ),
        AgentToolDefinition(
            name = TOOL_GET_DEVICE_MEMORY,
            description = "Inspects the phone's active RAM guard tier, ExoPlayer buffer cap, and chat context budget.",
            riskLevel = ToolRiskLevel.READ_ONLY,
            parametersJsonSchema = schemaObject(
                required = emptyList(),
                properties = emptyMap(),
            ),
        ),
        AgentToolDefinition(
            name = TOOL_SAVE_VIDEO_TO_PLAYLIST,
            description = "Saves a StreamTube catalog video into an existing or new playlist in the local Library.",
            riskLevel = ToolRiskLevel.LOCAL_STATE_CHANGE,
            parametersJsonSchema = schemaObject(
                required = listOf("video_id", "playlist_title"),
                properties = mapOf(
                    "video_id" to ("string" to "Exact video ID from search_video_catalog."),
                    "playlist_title" to ("string" to "Playlist title (existing or new)."),
                ),
            ),
        ),
        AgentToolDefinition(
            name = TOOL_TOGGLE_SUBSCRIPTION,
            description = "Toggles subscription status for a StreamTube creator channel in Subscriptions.",
            riskLevel = ToolRiskLevel.LOCAL_STATE_CHANGE,
            parametersJsonSchema = schemaObject(
                required = listOf("channel_id"),
                properties = mapOf(
                    "channel_id" to ("string" to "Exact channel ID such as blender-open or blender-studio."),
                ),
            ),
        ),
    )

    fun findDefinition(name: String): AgentToolDefinition? =
        definitions.firstOrNull { it.name == name }

    fun describeForApproval(invocation: ToolCallInvocation): PendingToolApproval {
        val definition = findDefinition(invocation.name)
        val args = parseArgsObject(invocation.argumentsJson)
        val preview = if (args.size() == 0) "No arguments" else args.toString()

        val (title, summary) = when (invocation.name) {
            TOOL_WEB_SEARCH -> {
                val query = args.getString("query").ifBlank { "(empty)" }
                "Search the web" to "Query live web sources for \"$query\"."
            }
            TOOL_SEARCH_VIDEO_CATALOG -> {
                val query = args.getString("query").ifBlank { "all videos" }
                "Search StreamTube catalog" to "Look up local videos and Shorts matching \"$query\"."
            }
            TOOL_GET_DEVICE_MEMORY ->
                "Read device memory profile" to "Check RAM tier and buffer budget without reading personal data."
            TOOL_SAVE_VIDEO_TO_PLAYLIST -> {
                val videoId = args.getString("video_id")
                val playlist = args.getString("playlist_title")
                "Save video to playlist" to "Add \"$videoId\" into playlist \"$playlist\" in your Library."
            }
            TOOL_TOGGLE_SUBSCRIPTION -> {
                val channelId = args.getString("channel_id")
                "Update channel subscription" to "Toggle subscription state for channel \"$channelId\"."
            }
            else ->
                "Unknown tool (${invocation.name})" to "Unknown action requested; deny unless recognized."
        }

        return PendingToolApproval(
            requestId = invocation.id,
            toolName = invocation.name,
            humanTitle = title,
            humanSummary = summary,
            argumentsPreview = preview.take(220),
            riskLevel = definition?.riskLevel ?: ToolRiskLevel.LOCAL_STATE_CHANGE,
        )
    }

    fun buildGeminiToolsArray(): JsonArray {
        val declarations = JsonArray()
        for (def in definitions) {
            val fn = JsonObject().apply {
                addProperty("name", def.name)
                addProperty("description", def.description)
                add("parametersJsonSchema", def.parametersJsonSchema)
            }
            declarations.add(fn)
        }
        return JsonArray().apply {
            add(JsonObject().apply { add("functionDeclarations", declarations) })
        }
    }

    fun buildOpenAiToolsArray(): JsonArray {
        val tools = JsonArray()
        for (def in definitions) {
            val fnObj = JsonObject().apply {
                addProperty("name", def.name)
                addProperty("description", def.description)
                add("parameters", def.parametersJsonSchema)
            }
            tools.add(
                JsonObject().apply {
                    addProperty("type", "function")
                    add("function", fnObj)
                },
            )
        }
        return tools
    }

    private fun schemaObject(
        required: List<String>,
        properties: Map<String, Pair<String, String>>,
    ): JsonObject {
        val propsObj = JsonObject()
        for ((name, meta) in properties) {
            propsObj.add(
                name,
                JsonObject().apply {
                    addProperty("type", meta.first)
                    addProperty("description", meta.second)
                },
            )
        }
        val reqArr = JsonArray().apply { required.forEach { add(it) } }
        return JsonObject().apply {
            addProperty("type", "object")
            add("properties", propsObj)
            add("required", reqArr)
            addProperty("additionalProperties", false)
        }
    }

    private fun parseArgsObject(rawJson: String): JsonObject =
        try {
            val el = JsonParser.parseString(rawJson.ifBlank { "{}" })
            if (el.isJsonObject) el.asJsonObject else JsonObject()
        } catch (_: Exception) {
            JsonObject()
        }

    private fun JsonObject.getString(key: String): String =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
}

class AgentToolExecutor(
    private val webSearchGateway: WebSearchGateway,
    private val streamTubeRepository: StreamTubeRepository,
    private val resolveMemoryBudget: (LowRamPreference) -> MemoryBudget,
) {
    suspend fun execute(
        invocation: ToolCallInvocation,
        preferences: AgentPreferences,
    ): ToolExecutionOutcome {
        val args = parseArgs(invocation.argumentsJson)
        return when (invocation.name) {
            AgentToolRegistry.TOOL_WEB_SEARCH -> executeWebSearch(args, preferences)
            AgentToolRegistry.TOOL_SEARCH_VIDEO_CATALOG -> executeSearchCatalog(args)
            AgentToolRegistry.TOOL_GET_DEVICE_MEMORY -> executeMemoryProfile(preferences)
            AgentToolRegistry.TOOL_SAVE_VIDEO_TO_PLAYLIST -> executeSaveToPlaylist(args)
            AgentToolRegistry.TOOL_TOGGLE_SUBSCRIPTION -> executeToggleSubscription(args)
            else -> errorOutcome(
                summary = "Blocked unknown tool: ${invocation.name}",
                error = "Unsupported tool '${invocation.name}'",
            )
        }
    }

    private suspend fun executeWebSearch(
        args: JsonObject,
        preferences: AgentPreferences,
    ): ToolExecutionOutcome {
        val query = args.stringOrEmpty("query")
        if (query.isBlank()) {
            return errorOutcome("Missing search query", "Parameter 'query' is required.")
        }
        return when (val outcome = webSearchGateway.search(query, preferences, maxResults = 4)) {
            is WebSearchOutcome.Success -> {
                val resultsArr = JsonArray()
                for (citation in outcome.citations) {
                    resultsArr.add(
                        JsonObject().apply {
                            addProperty("title", citation.title)
                            addProperty("url", citation.url)
                            addProperty("snippet", citation.snippet)
                            addProperty("provider", citation.providerName)
                        },
                    )
                }
                val json = JsonObject().apply {
                    addProperty("provider", outcome.providerLabel)
                    addProperty("resultCount", outcome.citations.size)
                    add("results", resultsArr)
                }.toString()
                ToolExecutionOutcome(
                    resultJson = json,
                    summary = "Found ${outcome.citations.size} web source(s) via ${outcome.providerLabel}",
                    succeeded = true,
                    newCitations = outcome.citations,
                )
            }
            is WebSearchOutcome.Failed ->
                errorOutcome("Search failed: ${outcome.reason}", outcome.reason)
        }
    }

    private fun executeSearchCatalog(args: JsonObject): ToolExecutionOutcome {
        val query = args.stringOrEmpty("query")
        val categoryName = args.stringOrEmpty("category").uppercase(Locale.US)
        val category = VideoCategory.entries.firstOrNull { it.name == categoryName } ?: VideoCategory.ALL
        val matches = SampleVideoCatalog.filterVideos(
            source = SampleVideoCatalog.allPlayableItems,
            category = category,
            query = query,
        ).take(5)

        val itemsArr = JsonArray()
        for (video in matches) {
            itemsArr.add(
                JsonObject().apply {
                    addProperty("video_id", video.id)
                    addProperty("title", video.title)
                    addProperty("channel_id", video.channelId)
                    addProperty("channel_name", video.channelName)
                    addProperty("category", video.category.name)
                    addProperty("duration", video.durationLabel)
                    addProperty("is_short", video.isShort)
                },
            )
        }
        val json = JsonObject().apply {
            addProperty("matchCount", matches.size)
            add("videos", itemsArr)
        }.toString()
        return ToolExecutionOutcome(
            resultJson = json,
            summary = "Matched ${matches.size} StreamTube item(s) for \"$query\"",
            succeeded = true,
        )
    }

    private fun executeMemoryProfile(preferences: AgentPreferences): ToolExecutionOutcome {
        val budget = resolveMemoryBudget(preferences.lowRamPreference)
        val json = JsonObject().apply {
            addProperty("tier", budget.tier.label)
            addProperty("totalRamMb", budget.totalRamMb)
            addProperty("maxChatContextMessages", budget.maxChatContextMessages)
            addProperty("maxAttachmentImageEdgePx", budget.maxAttachmentImageEdgePx)
            addProperty("exoTargetBufferMb", budget.exoBufferConfig.targetBufferBytes / (1024 * 1024))
        }.toString()
        return ToolExecutionOutcome(
            resultJson = json,
            summary = "Profiled ${budget.tier.label} (${budget.maxChatContextMessages} msg window)",
            succeeded = true,
        )
    }

    private suspend fun executeSaveToPlaylist(args: JsonObject): ToolExecutionOutcome {
        val videoId = args.stringOrEmpty("video_id")
        val playlistTitle = args.stringOrEmpty("playlist_title")
        val video = SampleVideoCatalog.allPlayableItems.firstOrNull { it.id == videoId }
            ?: return errorOutcome(
                "Video not found: $videoId",
                "No StreamTube video exists with id '$videoId'. Call search_video_catalog first.",
            )
        if (playlistTitle.isBlank()) {
            return errorOutcome("Missing playlist title", "Parameter 'playlist_title' cannot be empty.")
        }

        var actionNote = ""
        val nextState = streamTubeRepository.update { current ->
            val existing = current.playlists.firstOrNull {
                it.title.equals(playlistTitle, ignoreCase = true)
            }
            if (existing != null) {
                if (video.id in existing.videoIds) {
                    actionNote = "already in \"${existing.title}\""
                    current
                } else {
                    actionNote = "added to \"${existing.title}\""
                    StreamTubeStateReducer.toggleVideoInPlaylist(current, existing.id, video.id)
                }
            } else {
                actionNote = "created playlist \"$playlistTitle\" with video"
                StreamTubeStateReducer.createPlaylist(current, playlistTitle, initialVideoId = video.id)
            }
        }
        val json = JsonObject().apply {
            addProperty("ok", true)
            addProperty("videoId", video.id)
            addProperty("videoTitle", video.title)
            addProperty("playlistCount", nextState.playlists.size)
            addProperty("status", actionNote)
        }.toString()
        return ToolExecutionOutcome(
            resultJson = json,
            summary = "${video.title}: $actionNote",
            succeeded = true,
        )
    }

    private suspend fun executeToggleSubscription(args: JsonObject): ToolExecutionOutcome {
        val channelId = args.stringOrEmpty("channel_id")
        val channel = SampleVideoCatalog.channels.firstOrNull { it.id == channelId }
            ?: return errorOutcome(
                "Channel not found: $channelId",
                "Unknown channel_id '$channelId'.",
            )
        val updated = streamTubeRepository.update { current ->
            StreamTubeStateReducer.toggleSubscription(current, channel.id)
        }
        val nowSubscribed = channel.id in updated.subscribedChannelIds
        val statusText = if (nowSubscribed) "Subscribed" else "Unsubscribed"
        val json = JsonObject().apply {
            addProperty("ok", true)
            addProperty("channelId", channel.id)
            addProperty("channelName", channel.name)
            addProperty("subscribed", nowSubscribed)
        }.toString()
        return ToolExecutionOutcome(
            resultJson = json,
            summary = "$statusText ${channel.name}",
            succeeded = true,
        )
    }

    private fun errorOutcome(summary: String, error: String): ToolExecutionOutcome {
        val json = JsonObject().apply { addProperty("error", error) }.toString()
        return ToolExecutionOutcome(resultJson = json, summary = summary, succeeded = false)
    }

    private fun parseArgs(rawJson: String): JsonObject =
        try {
            val el = JsonParser.parseString(rawJson.ifBlank { "{}" })
            if (el.isJsonObject) el.asJsonObject else JsonObject()
        } catch (_: Exception) {
            JsonObject()
        }

    private fun JsonObject.stringOrEmpty(key: String): String =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
}
