package com.xfire.game.simulation

enum class GameMode(
    val id: String,
    val title: String,
    val subtitle: String,
    val requiresInternet: Boolean,
    val botCount: Int,
    val hasSafeZone: Boolean,
) {
    TRAINING(
        id = "training",
        title = "Training Mode",
        subtitle = "Offline Solara Pier firing range, moving targets & weapon racks",
        requiresInternet = false,
        botCount = 0,
        hasSafeZone = false,
    ),
    OFFLINE_PRACTICE(
        id = "offline_practice",
        title = "Offline Practice",
        subtitle = "16-Contender Solo Battle Royale vs 15 labeled [AI] bots",
        requiresInternet = false,
        botCount = 15,
        hasSafeZone = true,
    ),
    SURVIVAL(
        id = "survival",
        title = "Survival Mode",
        subtitle = "Endure escalating [AI] hunter waves inside the closing storm",
        requiresInternet = false,
        botCount = 8,
        hasSafeZone = true,
    ),
    TEAM_4V4(
        id = "team_4v4",
        title = "Team 4v4 Clash",
        subtitle = "Your 4-Operative squad (You + 3 [AI] Allies) vs 4 [AI] Raiders",
        requiresInternet = false,
        botCount = 7,
        hasSafeZone = true,
    ),
    MULTIPLAYER(
        id = "multiplayer",
        title = "Online Battle Royale",
        subtitle = "Real WebSocket matchmaking & rooms (requires live wss:// relay)",
        requiresInternet = true,
        botCount = 0,
        hasSafeZone = true,
    ),
}
