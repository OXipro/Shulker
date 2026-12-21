package io.shulkermc.server

import java.util.Optional
import java.util.UUID

object Configuration {
    val NETWORK_ADMINS: List<UUID> =
        getOptionalStringEnv("SHULKER_NETWORK_ADMINS")
            .map {
                it.split(",")
                    .filter(String::isNotBlank)
                    .map(UUID::fromString)
            }
            .orElse(emptyList())

    val LIFECYCLE_STRATEGY: LifecycleStrategy =
        getOptionalStringEnv("SHULKER_SERVER_LIFECYCLE_STRATEGY")
            .map { value -> LifecycleStrategy.byEnvValue(value) }
            .orElse(LifecycleStrategy.ALLOCATE_WHEN_NOT_EMPTY)

    /**
     * Per-instance max players from the owning MinecraftServer / MinecraftServerFleet
     * (`spec.config.maxPlayers`), injected by the operator as SHULKER_SERVER_MAX_PLAYERS.
     * Same value written into server.properties max-players.
     */
    val USE_OPTIMAL_CHOICE: Boolean =
        getOptionalStringEnv("SHULKER_USE_OPTIMAL_CHOICE")
            .map { it.equals("true", ignoreCase = true) }
            .orElse(false)

    val OPTIMAL_CHOICE_GROUP: Optional<String> = getOptionalStringEnv("SHULKER_OC_GROUP")

    val OPTIMAL_CHOICE_REGION: Optional<String> = getOptionalStringEnv("SHULKER_OC_REGION")

    val OPTIMAL_CHOICE_CONFIG: Optional<String> = getOptionalStringEnv("SHULKER_OC_CONFIG")

    val OPTIMAL_CHOICE_REDIS_PREFIX: Optional<String> = getOptionalStringEnv("SHULKER_OC_REDIS_PREFIX")

    val MAX_PLAYERS: Int =
        getOptionalStringEnv("SHULKER_SERVER_MAX_PLAYERS")
            .map { it.toInt() }
            .orElse(0)

    private fun getOptionalStringEnv(name: String): Optional<String> = Optional.ofNullable(System.getenv(name))

    enum class LifecycleStrategy(private val strategy: String) {
        ALLOCATE_WHEN_NOT_EMPTY("AllocateWhenNotEmpty"),
        MANUAL("Manual"),
        ;

        companion object {
            fun byEnvValue(value: String): LifecycleStrategy {
                return requireNotNull(LifecycleStrategy.entries.find { it.strategy == value }) {
                    "Unknown lifecycle strategy: $value"
                }
            }
        }
    }
}
