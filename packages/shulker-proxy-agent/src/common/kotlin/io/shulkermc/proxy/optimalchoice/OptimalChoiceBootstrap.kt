package io.shulkermc.proxy.optimalchoice

import com.oxipro.optimalchoice.api.ChoiceService
import com.oxipro.optimalchoice.api.GroupSettings
import com.oxipro.optimalchoice.core.ChoiceEngine
import com.oxipro.optimalchoice.core.FriendSources
import com.oxipro.optimalchoice.core.GroupParser
import com.oxipro.optimalchoice.core.MemoryGroupCatalog
import com.oxipro.optimalchoice.core.OptimalChoice
import com.oxipro.optimalchoice.core.PartySources
import com.oxipro.optimalchoice.redis.RedisConnectionConfig
import com.oxipro.optimalchoice.redis.RedisStores
import io.shulkermc.cluster.api.ShulkerClusterAPIImpl
import io.shulkermc.proxy.Configuration
import java.io.File
import java.io.FileInputStream

class OptimalChoiceBootstrap(private val cluster: ShulkerClusterAPIImpl) {
    val choice: ChoiceService
    val groups: Collection<GroupSettings>

    init {
        val stores = RedisStores.using(
            cluster.jedisPool,
            RedisConnectionConfig.of("oc", 20, 6 * 60 * 60),
            cluster.selfReference.name,
        )
        val parsed = GroupParser()
        val settings = parsed.parse(readGroups())
        val catalog = MemoryGroupCatalog(settings)
        groups = catalog.all()
        stores.publishGroups(groups)
        choice = OptimalChoice(
            ChoiceEngine(stores.holds()),
            catalog,
            ShulkerCatalog(cluster),
            stores.loads(),
            stores.holds(),
            stores.sticky(),
            PartySources(),
            FriendSources(),
            32,
            null,
            stores,
        )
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
