package io.shulkermc.server.minestom

import com.oxipro.optimalchoice.api.ChoiceService
import com.oxipro.optimalchoice.api.ServerIdentity
import io.shulkermc.server.ShulkerServerAgentCommon
import io.shulkermc.server.minestom.config.PaperConfiguration
import io.shulkermc.server.minestom.config.ServerProperties
import net.minestom.server.MinecraftServer
import net.minestom.server.extras.bungee.BungeeCordProxy
import net.minestom.server.extras.velocity.VelocityProxy
import java.util.logging.Logger
import kotlin.system.exitProcess

@Suppress("unused")
class ShulkerServerAgentMinestom
    @JvmOverloads
    constructor(
        private val logger: Logger,
        serverInterface: ServerInterfaceMinestom = ServerInterfaceMinestom(),
    ) {
    companion object {
        @Suppress("ktlint:standard:property-naming")
        private var INSTANCE: ShulkerServerAgentMinestom? = null

        @Deprecated("Use an instantiable ShulkerServerAgentMinestom")
        @JvmStatic
        fun init(logger: Logger) {
            if (INSTANCE != null) {
                logger.warning("Tried to call initialize the Shulker Agent twice, ignoring")
                return
            }

            val instance = ShulkerServerAgentMinestom(logger)
            instance.initializeRuntime()
            MinecraftServer.getSchedulerManager().buildShutdownTask(instance::close)

            INSTANCE = instance
        }

        @Deprecated("Use an instantiable ShulkerServerAgentMinestom")
        @JvmStatic
        fun start() {
            checkNotNull(INSTANCE) { "Shulker Agent should have been initialized first" }
            INSTANCE!!.startListening()
        }
    }

    private lateinit var server: MinecraftServer
    private lateinit var serverProperties: ServerProperties
    private lateinit var paperConfig: PaperConfiguration

    val agent = ShulkerServerAgentCommon(serverInterface, this.logger)

    fun choice(): ChoiceService? = agent.optimalChoice?.choice

    fun identity(): ServerIdentity? = agent.optimalChoice?.identity

    fun initializeRuntime() {
        if (System.getenv("EXEC_DIRECTLY") != "true") {
            this.logger.severe("Please set the environment variable EXEC_DIRECTLY to true. It is required so the Minestom server can be shutdown properly.")
            exitProcess(1)
        }

        this.server = MinecraftServer.init()

        this.logger.info("Loading configuration files")
        this.serverProperties = ServerProperties.load()
        this.paperConfig = PaperConfiguration.load()

        if (this.paperConfig.proxies.velocity.enabled) {
            this.logger.info("Enabling Velocity middleware")
            VelocityProxy.enable(this.paperConfig.proxies.velocity.secret!!)
        } else {
            this.logger.info("Enabling BungeeCord middleware")
            BungeeCordProxy.enable()
        }

        startCluster()

        Runtime.getRuntime().addShutdownHook(
            object : Thread() {
                override fun run() {
                    logger.info("Shutdown signal received, stopping cleanly")
                    MinecraftServer.stopCleanly()
                }
            },
        )
    }

    fun startCluster() {
        this.agent.onServerInitialization()
    }

    fun startListening() {
        this.logger.info("Starting server on address ${this.serverProperties.serverIp}:${this.serverProperties.serverPort}")
        this.server.start(this.serverProperties.serverIp, this.serverProperties.serverPort)
    }

    fun drain() {
        this.agent.drain()
    }

    fun close() {
        this.agent.onServerShutdown()
    }
}
