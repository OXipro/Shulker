package io.shulkermc.proxy.velocity

import com.google.inject.Inject
import com.velocitypowered.api.event.Subscribe
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent
import com.velocitypowered.api.plugin.Plugin
import com.velocitypowered.api.proxy.ProxyServer
import io.shulkermc.proxy.ShulkerProxyAgentCommon
import io.shulkermc.proxy.VelocityBuildConfig
import com.oxipro.optimalchoice.api.ChoiceHost
import com.oxipro.optimalchoice.api.ChoiceRequest
import com.oxipro.optimalchoice.api.ChoiceService
import com.oxipro.optimalchoice.api.GroupSettings
import com.velocitypowered.api.command.SimpleCommand
import com.velocitypowered.api.proxy.Player
import io.shulkermc.proxy.Configuration
import io.shulkermc.proxy.velocity.commands.GlobalControlCommand
import net.kyori.adventure.text.Component
import io.shulkermc.proxy.velocity.commands.GlobalFindCommand
import io.shulkermc.proxy.velocity.commands.GlobalListCommand
import io.shulkermc.proxy.velocity.commands.GlobalTeleportCommand
import java.util.logging.Logger

@Plugin(
    id = "shulker-proxy-agent",
    name = "ShulkerProxyAgent",
    version = VelocityBuildConfig.VERSION,
    authors = ["Jérémy Levilain <jeremy@jeremylvln.fr>"],
)
class ShulkerProxyAgentVelocity @Inject constructor(
        val proxy: ProxyServer,
        logger: Logger,
    ) : ChoiceHost {
        val agent = ShulkerProxyAgentCommon(ProxyInterfaceVelocity(this, proxy), logger)

        override fun choice(): ChoiceService? = agent.optimalChoice?.choice

        @Subscribe
        fun onProxyInitialization(
            @Suppress("UNUSED_PARAMETER") event: ProxyInitializeEvent,
        ) {
            this.agent.onProxyInitialization()
            if (Configuration.USE_OPTIMAL_CHOICE) {
                registerOptimalChoice()
            }

            GlobalListCommand.register(this)
            GlobalTeleportCommand.register(this)
            GlobalFindCommand.register(this)
            GlobalControlCommand.register(this)
        }

        private fun registerOptimalChoice() {
            val bootstrap = this.agent.optimalChoice ?: return
            for (group in bootstrap.groups) {
                registerGroup(group, bootstrap.choice)
            }
        }

        private fun registerGroup(group: GroupSettings, choice: com.oxipro.optimalchoice.api.ChoiceService) {
            if (group.commands().isEmpty()) {
                return
            }
            val name = group.commands()[0]
            val aliases = group.commands().drop(1).toTypedArray()
            val meta = proxy.commandManager.metaBuilder(name).aliases(*aliases).plugin(this).build()
            proxy.commandManager.register(meta, object : SimpleCommand {
                override fun execute(invocation: SimpleCommand.Invocation) {
                    val player = invocation.source() as? Player ?: return
                    if (invocation.arguments().isNotEmpty()) {
                        player.sendMessage(Component.text("usage: /${invocation.alias()}"))
                        return
                    }
                    val region = Configuration.OPTIMAL_CHOICE_REGION.orElse(null)
                    val decision = choice.choose(ChoiceRequest(player.uniqueId, group.id(), region, emptyList()))
                    val serverName = decision.serverFor(player.uniqueId)
                    val server = if (serverName == null) null else proxy.getServer(serverName).orElse(null)
                    if (!decision.succeeded() || server == null) {
                        player.sendMessage(Component.text("No server is available."))
                        return
                    }
                    choice.remember(decision.groupId(), player.uniqueId, serverName)
                    player.createConnectionRequest(server).fireAndForget()
                }

                override fun hasPermission(invocation: SimpleCommand.Invocation): Boolean {
                    val permission = group.permission()
                    return permission.isNullOrBlank() || invocation.source().hasPermission(permission)
                }
            })
        }

        @Subscribe
        fun onProxyShutdown(
            @Suppress("UNUSED_PARAMETER") event: ProxyShutdownEvent,
        ) {
            this.agent.onProxyShutdown()
        }
    }
