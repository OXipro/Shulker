package io.shulkermc.server.paper

import com.oxipro.optimalchoice.api.ChoiceService
import io.shulkermc.server.ShulkerServerAgentCommon
import org.bukkit.plugin.ServicePriority
import org.bukkit.plugin.java.JavaPlugin

@Suppress("unused")
class ShulkerServerAgentPaper : JavaPlugin() {
    private val agent = ShulkerServerAgentCommon(ServerInterfacePaper(this), this.getLogger())

    override fun onEnable() {
        this.agent.onServerInitialization()
        val choice = this.agent.optimalChoice?.choice
        if (choice != null) {
            server.servicesManager.register(ChoiceService::class.java, choice, this, ServicePriority.Normal)
        }
    }

    override fun onDisable() {
        this.agent.onServerShutdown()
    }
}
