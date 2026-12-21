package io.shulkermc.proxy.tasks

import io.shulkermc.proxy.ProxyInterface
import io.shulkermc.proxy.ShulkerProxyAgentCommon
import java.util.concurrent.TimeUnit
import java.util.logging.Level

class LostServerPurgeTask(private val agent: ShulkerProxyAgentCommon) : Runnable {
    companion object {
        private const val INITIAL_DELAY_SECONDS = 5L
        private const val INTERVAL_SECONDS = 20L
    }

    fun schedule(): ProxyInterface.ScheduledTask {
        this.agent.logger.info("Stale servers will be purged every $INTERVAL_SECONDS seconds")
        return this.agent.proxyInterface.scheduleRepeatingTask(
            INITIAL_DELAY_SECONDS,
            INTERVAL_SECONDS,
            TimeUnit.SECONDS,
            this,
        )
    }

    override fun run() {
        try {
            val maybeLock = this.agent.cluster.cache.tryLockLostServersPurgeTask(this.agent.cluster.selfReference.name)
            maybeLock.ifPresent { lock ->
                lock.use { _ ->
                    val removed =
                        this.agent.cluster.cache.purgeStaleServers(
                            this.agent.serverDirectoryService.liveManagedNames(),
                        )
                    removed.forEach { name ->
                        this.agent.logger.info("Unregistered stale server $name")
                    }
                }
            }
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            this.agent.logger.log(Level.WARNING, "Failed to run stale server purge", e)
        }
    }
}
