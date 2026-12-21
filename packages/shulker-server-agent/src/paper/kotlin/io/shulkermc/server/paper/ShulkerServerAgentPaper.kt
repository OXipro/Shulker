package io.shulkermc.server.paper

import com.oxipro.optimalchoice.api.ChoiceService
import com.oxipro.optimalchoice.api.ServerIdentity
import com.oxipro.optimalchoice.api.ShutdownRedirect
import io.shulkermc.server.Configuration
import io.shulkermc.server.ShulkerServerAgentCommon
import org.bukkit.plugin.ServicePriority
import org.bukkit.plugin.java.JavaPlugin

@Suppress("unused")
class ShulkerServerAgentPaper : JavaPlugin() {
    private val agent = ShulkerServerAgentCommon(ServerInterfacePaper(this), this.getLogger())
    private var shutdownRedirect: ShutdownRedirect? = null

    override fun onEnable() {
        val existing = server.servicesManager.load(ChoiceService::class.java)
        this.agent.onServerInitialization(Configuration.USE_OPTIMAL_CHOICE && existing == null)
        val bootstrap = this.agent.optimalChoice ?: return
        val redirect = PaperShutdownRedirect(this.agent)
        this.shutdownRedirect = redirect
        server.servicesManager.register(ChoiceService::class.java, bootstrap.choice, this, ServicePriority.Normal)
        server.servicesManager.register(ServerIdentity::class.java, bootstrap.identity, this, ServicePriority.Normal)
        server.servicesManager.register(ShutdownRedirect::class.java, redirect, this, ServicePriority.Normal)
    }

    override fun onDisable() {
        this.agent.drain()
        this.shutdownRedirect = null
        server.servicesManager.unregisterAll(this)
        this.agent.onServerShutdown()
    }
}

private class PaperShutdownRedirect(
    private val agent: ShulkerServerAgentCommon,
) : ShutdownRedirect {
    private var enabled: Boolean = agent.optimalChoice?.topology?.shutdownRedirectEnabled ?: true

    override fun setEnabled(enabled: Boolean) {
        this.enabled = enabled
    }

    override fun enabled(): Boolean = enabled
}
