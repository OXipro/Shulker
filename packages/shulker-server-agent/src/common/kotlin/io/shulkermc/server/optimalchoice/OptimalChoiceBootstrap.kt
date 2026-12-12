package io.shulkermc.server.optimalchoice

import com.oxipro.optimalchoice.api.ChoiceService
import com.oxipro.optimalchoice.api.ServerIdentity
import com.oxipro.optimalchoice.api.ServerLoad
import com.oxipro.optimalchoice.core.ChoiceEngine
import com.oxipro.optimalchoice.core.FriendSources
import com.oxipro.optimalchoice.core.GroupParser
import com.oxipro.optimalchoice.core.MemoryGroupCatalog
import com.oxipro.optimalchoice.core.OptimalChoice
import com.oxipro.optimalchoice.core.PartySources
import com.oxipro.optimalchoice.redis.RedisConnectionConfig
import com.oxipro.optimalchoice.redis.RedisStores
import io.shulkermc.cluster.api.ShulkerClusterAPIImpl
import io.shulkermc.server.Configuration
import java.io.File
import java.io.FileInputStream

class OptimalChoiceBootstrap(private val cluster: ShulkerClusterAPIImpl, private val players: () -> Int) {
    val choice: ChoiceService

    init {
        val stores = RedisStores.using(
            cluster.jedisPool,
            RedisConnectionConfig.of("oc", 20, 6 * 60 * 60),
            cluster.selfReference.name,
        )
        val local = MemoryGroupCatalog(GroupParser().parse(readGroups()))
        val identity = ServerIdentity(
            cluster.selfReference.name,
            Configuration.OPTIMAL_CHOICE_GROUP.orElse(null),
            Configuration.OPTIMAL_CHOICE_REGION.orElse(null),
        )
        choice = OptimalChoice(
            ChoiceEngine(stores.holds()),
            PublishedGroupCatalog(stores.groups(), local),
            ShulkerCatalog(cluster),
            stores.loads(),
            stores.holds(),
            stores.sticky(),
            PartySources(),
            FriendSources(),
            32,
            identity,
            stores,
        )
    }

    fun report() {
        publish(true)
    }

    fun drain() {
        publish(false)
    }

    private fun publish(accepting: Boolean) {
        val count = players()
        val max = Configuration.MAX_PLAYERS
        val score = if (max <= 0) 1.0 else count.toDouble() / max
        choice.report(ServerLoad(
            cluster.selfReference.name,
            Configuration.OPTIMAL_CHOICE_GROUP.orElse(null),
            Configuration.OPTIMAL_CHOICE_REGION.orElse(null),
            count,
            max,
            score,
            -1.0,
            accepting,
        ))
    }

    private fun readGroups(): Any? {
        val path = Configuration.OPTIMAL_CHOICE_CONFIG.orElse(null) ?: return null
        val file = File(path)
        if (!file.isFile) {
            return null
        }
        return FileInputStream(file).use { GroupParser().load(it) }
    }
}
