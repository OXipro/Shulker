package io.shulkermc.proxy.handlers

import io.shulkermc.proxy.ShulkerProxyAgentCommon
import java.util.UUID

class TeleportPlayerOnServerHandler(private val agent: ShulkerProxyAgentCommon) {
    fun handle(
        playerId: UUID,
        serverName: String,
    ) {
        if (!this.agent.proxyInterface.hasServer(serverName)) {
            this.agent.logger.warning("Ignored player transfer to '$serverName': server is not in the proxy directory")
            return
        }
        this.agent.proxyInterface.teleportPlayerOnServer(playerId, serverName)
    }
}
