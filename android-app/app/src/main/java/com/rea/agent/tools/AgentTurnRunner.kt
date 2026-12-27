package com.rea.agent.tools

import com.google.gson.JsonObject
import com.rea.agent.model.AgentPreferences
import com.rea.agent.model.AiProvider
import com.rea.agent.model.ChatMessage
import com.rea.agent.model.PendingToolApproval
import com.rea.agent.model.PreparedAttachment
import com.rea.agent.model.SearchSourceCitation
import com.rea.agent.model.ThinkingStage
import com.rea.agent.model.ToolExecutionRecord
import com.rea.agent.network.AgentTurnContext
import com.rea.agent.network.FallbackChatOrchestrator
import com.rea.agent.network.OrchestratorEvent
import com.rea.agent.network.ToolContinuationResult
import com.rea.agent.network.ToolContinuationTurn
import com.rea.agent.search.SearchResultFormatter
import com.rea.agent.search.WebSearchGateway
import com.rea.agent.search.WebSearchOutcome
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

sealed interface AgentTurnEvent {
    data class StageChanged(val stage: ThinkingStage, val note: String? = null) : AgentTurnEvent
    data class ProviderSelected(val providerId: String, val providerLabel: String, val modelId: String, val isFallback: Boolean) : AgentTurnEvent
    data class SwitchedFallback(val fromLabel: String, val toLabel: String, val reason: String) : AgentTurnEvent
    data class TextDelta(val chunk: String) : AgentTurnEvent
    data class CitationsUpdated(val citations: List<SearchSourceCitation>) : AgentTurnEvent
    data class ToolRecordAdded(val record: ToolExecutionRecord) : AgentTurnEvent
    data class Completed(val providerId: String, val providerLabel: String, val modelId: String, val usedFallback: Boolean) : AgentTurnEvent
    data class Failed(val userMessage: String) : AgentTurnEvent
}

class AgentTurnRunner(
    private val orchestrator: FallbackChatOrchestrator,
    private val webSearchGateway: WebSearchGateway,
    private val toolExecutor: AgentToolExecutor,
) {
    fun runTurn(
        preferences: AgentPreferences,
        conversationHistory: List<ChatMessage>,
        latestPrompt: String,
        attachments: List<PreparedAttachment>,
        maxContextMessages: Int,
        requestApproval: suspend (PendingToolApproval) -> Boolean,
    ): Flow<AgentTurnEvent> = flow {
        val citations = mutableListOf<SearchSourceCitation>()
        var searchContextBlock: String? = null

        if (preferences.webSearchEnabled && latestPrompt.isNotBlank()) {
            emit(AgentTurnEvent.StageChanged(ThinkingStage.SEARCHING, "Searching web via ${preferences.searchProvider.displayName}..."))
            when (val searchOutcome = webSearchGateway.search(latestPrompt, preferences, maxResults = 4)) {
                is WebSearchOutcome.Success -> {
                    citations.addAll(searchOutcome.citations)
                    searchContextBlock = searchOutcome.promptContextBlock
                    if (citations.isNotEmpty()) {
                        emit(AgentTurnEvent.CitationsUpdated(SearchResultFormatter.deduplicateHttpsCitations(citations, 8)))
                        emit(
                            AgentTurnEvent.StageChanged(
                                ThinkingStage.REASONING,
                                "Grounded with ${citations.size} web source(s) (${searchOutcome.providerLabel})",
                            ),
                        )
                    } else {
                        emit(
                            AgentTurnEvent.StageChanged(
                                ThinkingStage.REASONING,
                                "Web search returned 0 hits (${searchOutcome.providerLabel}); continuing directly",
                            ),
                        )
                    }
                }
                is WebSearchOutcome.Failed -> {
                    emit(
                        AgentTurnEvent.StageChanged(
                            ThinkingStage.REASONING,
                            "Web search skipped: ${searchOutcome.reason}",
                        ),
                    )
                }
            }
        }

        val continuationRounds = mutableListOf<ToolContinuationTurn>()
        var activePreferences = preferences
        var anyFallbackUsed = false

        for (roundIndex in 0 until MAX_TOOL_ROUNDS) {
            val includeTools = activePreferences.toolsEnabled && roundIndex < MAX_TOOL_ROUNDS - 1
            val turnContext = AgentTurnContext(
                attachmentsForLatestUserTurn = attachments,
                searchContextBlock = searchContextBlock,
                continuationRounds = continuationRounds.toList(),
                includeTools = includeTools,
            )

            var requestedTools: OrchestratorEvent.ToolCallsRequested? = null
            var roundCompleted: OrchestratorEvent.Completed? = null
            var roundFailed: OrchestratorEvent.Failed? = null

            orchestrator.streamWithFallback(
                preferences = activePreferences,
                messages = conversationHistory,
                maxContextMessages = maxContextMessages,
                turnContext = turnContext,
            ).collect { ev ->
                when (ev) {
                    is OrchestratorEvent.AttemptStarted -> {
                        if (ev.isFallback) anyFallbackUsed = true
                        emit(AgentTurnEvent.ProviderSelected(ev.providerId, ev.providerLabel, ev.modelId, ev.isFallback))
                    }
                    is OrchestratorEvent.ThinkingActivity -> emit(AgentTurnEvent.StageChanged(ev.stage))
                    is OrchestratorEvent.SwitchedFallback -> {
                        anyFallbackUsed = true
                        emit(AgentTurnEvent.SwitchedFallback(ev.fromLabel, ev.toLabel, ev.reason))
                    }
                    is OrchestratorEvent.TextDelta -> emit(AgentTurnEvent.TextDelta(ev.chunk))
                    is OrchestratorEvent.ToolCallsRequested -> {
                        if (ev.usedFallback) anyFallbackUsed = true
                        requestedTools = ev
                    }
                    is OrchestratorEvent.Completed -> roundCompleted = ev
                    is OrchestratorEvent.Failed -> roundFailed = ev
                }
            }

            if (roundFailed != null) {
                emit(AgentTurnEvent.Failed(roundFailed!!.userMessage))
                return@flow
            }
            if (roundCompleted != null) {
                val c = roundCompleted!!
                emit(
                    AgentTurnEvent.Completed(
                        providerId = c.providerId,
                        providerLabel = c.providerLabel,
                        modelId = c.modelId,
                        usedFallback = anyFallbackUsed || c.usedFallback,
                    ),
                )
                return@flow
            }

            val toolBatch = requestedTools
            if (toolBatch == null) {
                emit(AgentTurnEvent.Failed("Provider ended without completing response."))
                return@flow
            }

            val resolvedProvider = AiProvider.fromId(toolBatch.providerId)
            activePreferences = activePreferences.copy(
                selectedProvider = resolvedProvider,
                fallbackEnabled = false,
            )

            val roundResults = mutableListOf<ToolContinuationResult>()
            for (invocation in toolBatch.calls) {
                val approvalSpec = AgentToolRegistry.describeForApproval(invocation)
                emit(
                    AgentTurnEvent.StageChanged(
                        ThinkingStage.WAITING_APPROVAL,
                        "Awaiting approval: ${approvalSpec.humanTitle}",
                    ),
                )
                val approved = requestApproval(approvalSpec)
                if (!approved) {
                    val deniedJson = JsonObject().apply {
                        addProperty("error", "User denied permission to run '${invocation.name}'. Respect this choice.")
                    }.toString()
                    roundResults.add(ToolContinuationResult(invocation, deniedJson))
                    emit(
                        AgentTurnEvent.ToolRecordAdded(
                            ToolExecutionRecord(
                                toolName = invocation.name,
                                summary = "Denied: ${approvalSpec.humanTitle}",
                                approved = false,
                                succeeded = false,
                            ),
                        ),
                    )
                } else {
                    emit(
                        AgentTurnEvent.StageChanged(
                            ThinkingStage.THINKING_TOOLS,
                            "Executing approved action: ${approvalSpec.humanTitle}",
                        ),
                    )
                    val outcome = toolExecutor.execute(invocation, activePreferences)
                    if (outcome.newCitations.isNotEmpty()) {
                        citations.addAll(outcome.newCitations)
                        emit(
                            AgentTurnEvent.CitationsUpdated(
                                SearchResultFormatter.deduplicateHttpsCitations(citations, 8),
                            ),
                        )
                    }
                    roundResults.add(ToolContinuationResult(invocation, outcome.resultJson))
                    emit(
                        AgentTurnEvent.ToolRecordAdded(
                            ToolExecutionRecord(
                                toolName = invocation.name,
                                summary = outcome.summary,
                                approved = true,
                                succeeded = outcome.succeeded,
                            ),
                        ),
                    )
                }
            }

            continuationRounds.add(
                ToolContinuationTurn(
                    assistantText = toolBatch.assistantText,
                    results = roundResults,
                ),
            )
            emit(AgentTurnEvent.StageChanged(ThinkingStage.REASONING, "Synthesizing tool output..."))
        }

        emit(AgentTurnEvent.Failed("Reached maximum tool rounds ($MAX_TOOL_ROUNDS) for this turn."))
    }

    companion object {
        const val MAX_TOOL_ROUNDS = 4
    }
}
