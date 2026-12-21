package io.shulkermc.server.optimalchoice

import com.oxipro.optimalchoice.api.ChoiceRequest
import com.oxipro.optimalchoice.api.ChoiceService
import com.oxipro.optimalchoice.api.GroupCatalog
import com.oxipro.optimalchoice.api.ServerIdentity
import com.oxipro.optimalchoice.api.ServerLoad
import com.oxipro.optimalchoice.core.ChoiceEngine
import com.oxipro.optimalchoice.core.FriendSources
import com.oxipro.optimalchoice.core.MemoryGroupCatalog
import com.oxipro.optimalchoice.core.OptimalChoice
import com.oxipro.optimalchoice.core.PartySources
import com.oxipro.optimalchoice.redis.RedisStores
import io.shulkermc.cluster.api.ShulkerClusterAPIImpl
import io.shulkermc.server.Configuration
import java.util.UUID
import java.util.logging.Level
import java.util.logging.Logger

class OptimalChoiceBootstrap(
    private val cluster: ShulkerClusterAPIImpl,
    private val tags: List<String>,
    private val players: () -> Int,
    private val logger: Logger,
    topology: OptimalChoiceTopology = OptimalChoiceTopology.load(),
) : AutoCloseable {
    private val stores: RedisStores =
        RedisStores.using(
            cluster.jedisPool,
            topology.redis,
            cluster.selfReference.name,
        )
    val topology: OptimalChoiceTopology = topology
    val identity: ServerIdentity
    val choice: ChoiceService
    val heartbeatSeconds: Int = topology.heartbeatSeconds
    private var accepting: Boolean = true
    private var draining: Boolean = false
    private var closed: Boolean = false

    init {
        val local = MemoryGroupCatalog(topology.groups)
        val catalog = PublishedGroupCatalog(stores.groups(), local)
        identity =
            ServerIdentity(
                cluster.selfReference.name,
                resolveGroup(catalog),
                Configuration.OPTIMAL_CHOICE_REGION.orElse(null),
            )
        choice =
            OptimalChoice(
                ChoiceEngine(stores.holds()),
                catalog,
                ShulkerCatalog(cluster),
                stores.loads(),
                stores.holds(),
                stores.sticky(),
                PartySources(),
                FriendSources(),
                topology.friendCap,
                identity,
                stores,
            )
    }

    fun start() {
        report()
    }

    fun report() {
        if (closed) {
            return
        }
        publish(accepting)
    }

    fun drain() {
        if (closed || draining) {
            return
        }
        draining = true
        accepting = false
        publish(false)
        redirectOnlinePlayers()
    }

    override fun close() {
        if (closed) {
            return
        }
        closed = true
        try {
            stores.loads().retire(cluster.selfReference.name)
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            logger.log(Level.WARNING, "Failed to retire Optimal Choice load", e)
        }
        stores.close()
    }

    private fun redirectOnlinePlayers() {
        if (!topology.shutdownRedirectEnabled) {
            return
        }
        val fixed = topology.shutdownRedirectServer.takeIf { it.isNotBlank() }
        if (fixed != null && fixed == identity.name()) {
            logger.warning("shutdown-redirect.server is this server")
            return
        }
        val group = topology.shutdownRedirectGroup.takeIf { it.isNotBlank() } ?: identity.group()
        val online = cluster.cache.listPlayersInServer(identity.name())
        for (playerId in online) {
            redirect(playerId, fixed, group)
        }
    }

    private fun redirect(
        playerId: UUID,
        fixed: String?,
        group: String?,
    ) {
        if (fixed != null) {
            cluster.teleportPlayerOnServer(playerId, fixed)
            return
        }
        if (group.isNullOrBlank()) {
            return
        }
        val server =
            choice.choose(
                ChoiceRequest(playerId, group, identity.region(), listOf(playerId)),
            ).serverFor(playerId)
        if (server == null || server == identity.name()) {
            if (server != null) {
                choice.release(server, 1)
            }
            return
        }
        try {
            cluster.teleportPlayerOnServer(playerId, server)
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            logger.log(Level.WARNING, "Failed to redirect $playerId to $server", e)
            choice.release(server, 1)
        }
    }

    private fun publish(acceptingPlayers: Boolean) {
        val count = players()
        val max = Configuration.MAX_PLAYERS
        val score = if (max <= 0) 1.0 else count.toDouble() / max
        choice.report(
            ServerLoad(
                identity.name(),
                identity.group(),
                identity.region(),
                count,
                max,
                score,
                -1.0,
                acceptingPlayers,
            ),
        )
    }

    private fun resolveGroup(catalog: GroupCatalog): String? {
        val explicit = Configuration.OPTIMAL_CHOICE_GROUP.orElse(null)
        if (!explicit.isNullOrBlank()) {
            return explicit
        }
        for (tag in tags) {
            val match =
                catalog.all().firstOrNull { group -> group.tag().equals(tag, ignoreCase = true) }
            if (match != null) {
                return match.id()
            }
        }
        return tags.firstOrNull()
    }
}
