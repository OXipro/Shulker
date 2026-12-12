package io.shulkermc.server.optimalchoice

import com.oxipro.optimalchoice.api.ServerCatalog
import io.shulkermc.cluster.api.ShulkerClusterAPI
import java.util.UUID

class ShulkerCatalog(private val cluster: ShulkerClusterAPI) : ServerCatalog {
    override fun serverOf(player: UUID): String? {
        return cluster.getPlayerPosition(player).map { it.serverName }.orElse(null)
    }

    override fun serverOf(players: Collection<UUID>): Map<UUID, String> {
        val found = LinkedHashMap<UUID, String>()
        for (player in players) {
            val server = serverOf(player)
            if (server != null) {
                found[player] = server
            }
        }
        return found
    }
}
