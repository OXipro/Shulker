package io.shulkermc.proxy.api

import io.shulkermc.proxy.ShulkerProxyAgentCommon
import java.util.UUID

class ShulkerProxyAPIImpl(private val agent: ShulkerProxyAgentCommon) : ShulkerProxyAPI() {
    override fun askShutdown() = this.agent.shutdown()

    override fun getServersByTag(tag: String): Set<String> = this.agent.serverDirectoryService.getServersByTag(tag)

    override fun rankServersByTag(tag: String): List<String> {
        val ranked =
            this.agent.optimalChoice
                ?.choice
                ?.serversByTag(tag)
                ?.map { snapshot -> snapshot.name() }
                .orEmpty()
        if (ranked.isNotEmpty()) {
            return ranked
        }
        return getServersByTag(tag).toList()
    }

    override fun chooseServerByTag(
        playerId: UUID,
        tag: String,
    ): String? = this.agent.optimalChoice?.chooseTagged(playerId, tag)

    override fun chooseGroup(
        playerId: UUID,
        groupId: String,
    ): String? {
        return this.agent.optimalChoice?.chooseGroup(playerId, groupId)
    }
}
