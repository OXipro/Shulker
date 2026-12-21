package io.shulkermc.proxy.optimalchoice

import com.oxipro.optimalchoice.api.ChoiceRequest
import com.oxipro.optimalchoice.api.ChoiceService
import com.oxipro.optimalchoice.api.GroupSettings
import com.oxipro.optimalchoice.core.ChoiceEngine
import com.oxipro.optimalchoice.core.FriendSources
import com.oxipro.optimalchoice.core.MemoryGroupCatalog
import com.oxipro.optimalchoice.core.OptimalChoice
import com.oxipro.optimalchoice.core.PartySources
import com.oxipro.optimalchoice.redis.RedisStores
import io.shulkermc.cluster.api.ShulkerClusterAPIImpl
import io.shulkermc.proxy.Configuration
import java.util.UUID

class OptimalChoiceBootstrap(
    private val cluster: ShulkerClusterAPIImpl,
    topology: OptimalChoiceTopology = OptimalChoiceTopology.load(),
) : AutoCloseable {
    private val stores: RedisStores =
        RedisStores.using(
            cluster.jedisPool,
            topology.redis,
            cluster.selfReference.name,
        )
    val topology: OptimalChoiceTopology = topology
    val choice: ChoiceService
    val groups: Collection<GroupSettings>
    private var closed: Boolean = false

    init {
        val catalog = MemoryGroupCatalog(topology.groups)
        groups = catalog.all()
        stores.publishGroups(groups)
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
                null,
                stores,
            )
    }

    fun start() {
        sweep()
    }

    fun sweep() {
        if (closed) {
            return
        }
        stores.publishGroups(groups)
        for (group in groups) {
            choice.servers(group.id())
        }
    }

    fun groupByTag(tag: String): GroupSettings? {
        return groups.firstOrNull { group -> group.tag().equals(tag, ignoreCase = true) }
    }

    fun chooseTagged(
        playerId: UUID,
        tag: String,
    ): String? {
        val group = groupByTag(tag) ?: return null
        return chooseGroup(playerId, group.id())
    }

    fun chooseGroup(
        playerId: UUID,
        groupId: String,
    ): String? {
        val region = Configuration.OPTIMAL_CHOICE_REGION.orElse(null)
        val decision = choice.choose(ChoiceRequest(playerId, groupId, region, emptyList()))
        val serverName = decision.serverFor(playerId) ?: return null
        if (!decision.succeeded()) {
            return null
        }
        choice.remember(decision.groupId(), playerId, serverName)
        return serverName
    }

    override fun close() {
        if (closed) {
            return
        }
        closed = true
        stores.close()
    }
}
