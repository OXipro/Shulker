package io.shulkermc.proxy.tasks

import io.shulkermc.proxy.ProxyInterface
import io.shulkermc.proxy.ShulkerProxyAgentCommon
import java.util.concurrent.TimeUnit
import java.util.logging.Level

class LostProxyPurgeTask(private val agent: ShulkerProxyAgentCommon) : Runnable {
    companion object {
        private const val PROXY_LOST_PURGE_INTERVAL_MINUTES = 1L
        private const val PROXY_LOST_MILLIS_THRESHOLD = 1000L * 60 * 5
    }

    fun schedule(): ProxyInterface.ScheduledTask {
        this.agent.logger.info("Lost proxy will be purged every $PROXY_LOST_PURGE_INTERVAL_MINUTES minutes")
        return this.agent.proxyInterface.scheduleRepeatingTask(
            PROXY_LOST_PURGE_INTERVAL_MINUTES,
            PROXY_LOST_PURGE_INTERVAL_MINUTES,
            TimeUnit.MINUTES,
            this,
        )
    }

    override fun run() {
        try {
            val maybeLock =
                this.agent.cluster.cache.tryLockLostProxiesPurgeTask(this.agent.cluster.selfReference.name)

            maybeLock.ifPresent { lock ->
                lock.use { _ ->
                    this.agent.cluster.cache.purgeProxiesWithoutInfo().forEach { name ->
                        this.agent.logger.info("Unregistered proxy $name with an expired Redis entry")
                    }
                    this.agent.cluster.cache.listRegisteredProxies()
                        .filter {
                            System.currentTimeMillis() - it.lastSeenAt.toEpochMilli() > PROXY_LOST_MILLIS_THRESHOLD
                        }
                        .forEach { proxy ->
                            this.agent.cluster.cache.unregisterProxy(proxy.name)
                            this.agent.logger.info("Unregistered lost proxy ${proxy.name}")
                        }
                }
            }
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            this.agent.logger.log(Level.WARNING, "Failed to run lost proxy purge task", e)
        }
    }
}
