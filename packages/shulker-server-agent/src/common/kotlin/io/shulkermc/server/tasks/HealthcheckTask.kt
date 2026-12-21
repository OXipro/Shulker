package io.shulkermc.server.tasks

import io.shulkermc.server.ServerInterface
import io.shulkermc.server.ShulkerServerAgentCommon
import java.util.concurrent.TimeUnit
import java.util.logging.Level

class HealthcheckTask(private val agent: ShulkerServerAgentCommon) : Runnable {
    companion object {
        private const val HEALTHCHECK_INTERVAL_SECONDS = 5L
    }

    fun schedule(): ServerInterface.ScheduledTask {
        return this.agent.serverInterface.scheduleRepeatingTask(
            0L,
            HEALTHCHECK_INTERVAL_SECONDS,
            TimeUnit.SECONDS,
            this,
        )
    }

    override fun run() {
        try {
            this.agent.cluster.agonesGateway.sendHealthcheck()
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            this.agent.logger.log(Level.WARNING, "Failed to send Agones healthcheck", e)
        }

        try {
            this.agent.refreshCachePresence()
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            this.agent.logger.log(Level.WARNING, "Failed to refresh server presence in Redis", e)
        }
    }
}
