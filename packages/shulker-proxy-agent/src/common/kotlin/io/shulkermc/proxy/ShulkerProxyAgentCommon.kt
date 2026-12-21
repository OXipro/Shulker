package io.shulkermc.proxy

import io.shulkermc.cluster.api.ShulkerClusterAPIImpl
import io.shulkermc.proxy.adapters.filesystem.FileSystemAdapter
import io.shulkermc.proxy.adapters.filesystem.LocalFileSystemAdapter
import io.shulkermc.proxy.api.ShulkerProxyAPIImpl
import io.shulkermc.proxy.handlers.DrainProxyHandler
import io.shulkermc.proxy.handlers.ReconnectPlayerOnProxyHandler
import io.shulkermc.proxy.handlers.TeleportPlayerOnServerHandler
import io.shulkermc.proxy.optimalchoice.OptimalChoiceBootstrap
import io.shulkermc.proxy.services.PlayerMovementService
import io.shulkermc.proxy.services.ProxyLifecycleService
import io.shulkermc.proxy.services.ServerDirectoryService
import io.shulkermc.proxy.tasks.HealthcheckTask
import io.shulkermc.proxy.tasks.LostProxyPurgeTask
import io.shulkermc.proxy.tasks.LostServerPurgeTask
import java.lang.Exception
import java.util.concurrent.TimeUnit
import java.util.logging.Level
import java.util.logging.Logger

class ShulkerProxyAgentCommon(val proxyInterface: ProxyInterface, val logger: Logger) {
    lateinit var cluster: ShulkerClusterAPIImpl
    lateinit var api: ShulkerProxyAPIImpl

    // Adapters
    lateinit var fileSystem: FileSystemAdapter

    // Services
    lateinit var serverDirectoryService: ServerDirectoryService
    lateinit var playerMovementService: PlayerMovementService
    lateinit var proxyLifecycleService: ProxyLifecycleService

    var optimalChoice: OptimalChoiceBootstrap? = null
        private set

    // Tasks
    private lateinit var healthcheckTask: ProxyInterface.ScheduledTask
    private lateinit var lostProxyPurgeTask: ProxyInterface.ScheduledTask
    private var lostServerPurgeTask: ProxyInterface.ScheduledTask? = null
    private var optimalChoiceSweep: ProxyInterface.ScheduledTask? = null

    fun onProxyInitialization() {
        try {
            this.cluster = ShulkerClusterAPIImpl(this.logger)
            this.api = ShulkerProxyAPIImpl(this)

            this.fileSystem = LocalFileSystemAdapter()

            this.serverDirectoryService = ServerDirectoryService(this)
            this.playerMovementService = PlayerMovementService(this)
            this.proxyLifecycleService = ProxyLifecycleService(this)

            this.cluster.pubSub.onTeleportPlayerOnServer(TeleportPlayerOnServerHandler(this)::handle)
            this.cluster.pubSub.onDrainProxy(DrainProxyHandler(this)::handle)
            this.cluster.pubSub.onReconnectPlayerToCluster(ReconnectPlayerOnProxyHandler(this)::handle)

            this.healthcheckTask = HealthcheckTask(this).schedule()
            this.lostProxyPurgeTask = LostProxyPurgeTask(this).schedule()
            this.lostServerPurgeTask = LostServerPurgeTask(this).schedule()

            if (Configuration.NETWORK_ADMINS.isNotEmpty()) {
                this.proxyInterface.prepareNetworkAdminsPermissions(Configuration.NETWORK_ADMINS)
                this.logger.info(
                    "Created listener for ${Configuration.NETWORK_ADMINS.size} network administrators",
                )
            }

            this.cluster.cache.registerProxy(
                proxyName = this.cluster.selfReference.name,
                proxyCapacity = this.proxyInterface.getPlayerCapacity(),
                fleetName = this.cluster.owningFleetReference.map { it.name }.orElse(null),
                tags = emptyList(),
                acceptingPlayers = true,
            )
            this.cluster.agonesGateway.setReady()

            if (Configuration.USE_OPTIMAL_CHOICE) {
                val bootstrap = OptimalChoiceBootstrap(this.cluster)
                bootstrap.start()
                this.optimalChoice = bootstrap
                this.optimalChoiceSweep =
                    this.proxyInterface.scheduleRepeatingTask(
                        bootstrap.topology.heartbeatSeconds.toLong(),
                        bootstrap.topology.heartbeatSeconds.toLong(),
                        TimeUnit.SECONDS,
                    ) { bootstrap.sweep() }
                this.logger.info("Optimal Choice loaded")
            }

            this.logger.info("Proxy is ready")
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            this.logger.log(Level.SEVERE, "Shulker Agent crashed, stopping proxy", e)
        }
    }

    fun onProxyShutdown() {
        this.shutdown()
    }

    fun shutdown() {
        this.cluster.cache.unregisterProxy(this.cluster.selfReference.name)

        try {
            this.logger.info("Trying to reconnect everyone to cluster")
            this.playerMovementService.reconnectEveryoneToCluster()
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            this.logger.log(Level.WARNING, "Failed to reconnect everyone to cluster, connected players will be disconnected", e)
        }

        try {
            if (this::healthcheckTask.isInitialized) {
                this.healthcheckTask.cancel()
            }
            if (this::lostProxyPurgeTask.isInitialized) {
                this.lostProxyPurgeTask.cancel()
            }
            this.lostServerPurgeTask?.cancel()
            this.optimalChoiceSweep?.cancel()

            if (this::proxyLifecycleService.isInitialized) {
                this.proxyLifecycleService.destroy()
            }
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            this.logger.log(Level.SEVERE, "Failed to properly terminate services", e)
        }

        try {
            this.optimalChoice?.close()
            this.optimalChoice = null
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            this.logger.log(Level.WARNING, "Failed to close Optimal Choice", e)
        }

        this.cluster.close()
    }
}
