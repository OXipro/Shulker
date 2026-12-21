package io.shulkermc.server

import io.shulkermc.cluster.api.ShulkerClusterAPIImpl
import io.shulkermc.cluster.api.adapters.cache.CacheAdapter
import io.shulkermc.server.api.ShulkerServerAPIImpl
import io.shulkermc.server.optimalchoice.OptimalChoiceBootstrap
import io.shulkermc.server.services.PlayerMovementService
import io.shulkermc.server.tasks.HealthcheckTask
import java.lang.Exception
import java.util.concurrent.TimeUnit
import java.util.logging.Level
import java.util.logging.Logger

class ShulkerServerAgentCommon(val serverInterface: ServerInterface, val logger: Logger) {
    companion object {
        private const val SUMMON_LABEL_NAME = "shulkermc.io/summoned"
        private const val SUMMON_TIMEOUT_MINUTES = 5L
        private const val SERVER_TAGS_ANNOTATION = "minecraftserver.shulkermc.io/tags"
        private const val AGONES_FLEET_LABEL = "agones.dev/fleet"
    }

    lateinit var cluster: ShulkerClusterAPIImpl
    lateinit var api: ShulkerServerAPIImpl

    // Services
    lateinit var playerMovementService: PlayerMovementService

    // Tasks
    private lateinit var healthcheckTask: ServerInterface.ScheduledTask
    private var summonTimeoutTask: ServerInterface.ScheduledTask? = null
    var optimalChoice: OptimalChoiceBootstrap? = null
        private set
    private var optimalChoiceReport: ServerInterface.ScheduledTask? = null

    fun onServerInitialization(startOptimalChoice: Boolean = Configuration.USE_OPTIMAL_CHOICE) {
        try {
            this.cluster = ShulkerClusterAPIImpl(this.logger)
            this.api = ShulkerServerAPIImpl(this)

            this.playerMovementService = PlayerMovementService(this)

            this.healthcheckTask = HealthcheckTask(this).schedule()

            if (Configuration.NETWORK_ADMINS.isNotEmpty()) {
                this.serverInterface.prepareNetworkAdminsPermissions(Configuration.NETWORK_ADMINS)
                this.logger.info(
                    "Created listener for ${Configuration.NETWORK_ADMINS.size} network administrators",
                )
            }

            if (this.cluster.selfGameServer.objectMeta.containsLabels(SUMMON_LABEL_NAME)) {
                this.logger.info(
                    "This server was summoned manually, it will be shutdown automatically in $SUMMON_TIMEOUT_MINUTES minutes",
                )
                this.summonTimeoutTask = this.createSummonTimeoutTask()
            }

            this.registerSelfInCache()
            this.cluster.agonesGateway.setReady()
            if (startOptimalChoice) {
                val bootstrap =
                    OptimalChoiceBootstrap(
                        this.cluster,
                        this.selfTags(),
                        { this.serverInterface.getPlayerCount() },
                        this.logger,
                    )
                bootstrap.start()
                this.optimalChoice = bootstrap
                this.optimalChoiceReport =
                    this.serverInterface.scheduleRepeatingTask(
                        0L,
                        bootstrap.heartbeatSeconds.toLong(),
                        TimeUnit.SECONDS,
                        bootstrap::report,
                    )
                this.logger.info("Optimal Choice loaded")
            }
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            this.logger.log(Level.SEVERE, "Shulker Agent crashed, stopping server", e)
            this.shutdown()
        }
    }

    fun drain() {
        try {
            this.optimalChoiceReport?.cancel()
            this.optimalChoiceReport = null
            this.optimalChoice?.drain()
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            this.logger.log(Level.WARNING, "Failed to drain Optimal Choice", e)
        }
        try {
            if (this::cluster.isInitialized) {
                this.cluster.cache.updateServerAcceptingPlayers(this.cluster.selfReference.name, false)
            }
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            this.logger.log(Level.WARNING, "Failed to mark server as not accepting players", e)
        }
    }

    fun onServerShutdown() {
        this.shutdown()
    }

    fun shutdown() {
        this.drain()

        try {
            this.optimalChoice?.close()
            this.optimalChoice = null
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            this.logger.log(Level.WARNING, "Failed to close Optimal Choice", e)
        }

        try {
            if (this::cluster.isInitialized) {
                this.cluster.cache.unregisterServer(this.cluster.selfReference.name)
            }
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            this.logger.log(Level.WARNING, "Failed to unregister server from cluster cache", e)
        }

        try {
            this.summonTimeoutTask?.cancel()

            if (this::healthcheckTask.isInitialized) {
                this.healthcheckTask.cancel()
            }
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            this.logger.log(Level.SEVERE, "Failed to properly terminate services", e)
        }

        if (this::cluster.isInitialized) {
            this.cluster.close()
        }
    }

    private fun selfTags(): List<String> {
        return this.cluster.selfGameServer.objectMeta.annotationsMap[SERVER_TAGS_ANNOTATION]
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()
    }

    private fun registerSelfInCache() {
        val objectMeta = this.cluster.selfGameServer.objectMeta
        val tags = this.selfTags()
        val fleetName =
            this.cluster.owningFleetReference
                .map { it.name }
                .orElse(objectMeta.labelsMap[AGONES_FLEET_LABEL])

        this.cluster.cache.registerServer(
            name = this.cluster.selfReference.name,
            fleetName = fleetName,
            tags = tags,
            maxPlayers = Configuration.MAX_PLAYERS,
            acceptingPlayers = true,
            address = null,
            source = CacheAdapter.SOURCE_MANAGED,
        )
        this.logger.info("Registered server '${this.cluster.selfReference.name}' in cluster cache")
    }

    fun refreshCachePresence() {
        if (!this::cluster.isInitialized) {
            return
        }
        val name = this.cluster.selfReference.name
        if (this.cluster.cache.getServer(name).isEmpty) {
            this.registerSelfInCache()
        }
        this.cluster.cache.heartbeatServer(name)
    }

    private fun createSummonTimeoutTask() =
        this.serverInterface.scheduleDelayedTask(
            SUMMON_TIMEOUT_MINUTES,
            TimeUnit.MINUTES,
        ) {
            this.cluster.agonesGateway.getState().thenAccept { state ->
                if (state == "Ready") {
                    this.logger.info("Server still in Ready state after $SUMMON_TIMEOUT_MINUTES minutes, asking shutdown")
                    this.cluster.agonesGateway.askShutdown()
                }
            }
        }
}
