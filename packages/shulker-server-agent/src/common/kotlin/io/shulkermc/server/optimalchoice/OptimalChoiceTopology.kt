package io.shulkermc.server.optimalchoice

import com.oxipro.optimalchoice.api.GroupSettings
import com.oxipro.optimalchoice.core.GroupParser
import com.oxipro.optimalchoice.redis.RedisConnectionConfig
import io.shulkermc.server.Configuration
import org.yaml.snakeyaml.Yaml
import java.io.File
import java.io.FileInputStream

class OptimalChoiceTopology private constructor(
    val groups: List<GroupSettings>,
    val friendCap: Int,
    val heartbeatSeconds: Int,
    val redis: RedisConnectionConfig,
    val shutdownRedirectEnabled: Boolean,
    val shutdownRedirectGroup: String,
    val shutdownRedirectServer: String,
) {
    companion object {
        const val DEFAULT_PATH = "/config/optimal-choice.yml"
        private const val DEFAULT_FRIEND_CAP = 32
        private const val DEFAULT_HEARTBEAT_SECONDS = 5
        private const val DEFAULT_LOAD_TTL_SECONDS = 20
        private const val DEFAULT_STICKY_TTL_SECONDS = 6 * 60 * 60
        private const val DEFAULT_PREFIX = "oc"

        fun load(path: String = Configuration.OPTIMAL_CHOICE_CONFIG.orElse(DEFAULT_PATH)): OptimalChoiceTopology {
            val file = File(path)
            if (!file.isFile) {
                return defaults()
            }
            FileInputStream(file).use { input ->
                val loaded = Yaml().load<Any>(input)
                val root = loaded as? Map<*, *> ?: return defaults()
                return from(root)
            }
        }

        private fun from(root: Map<*, *>): OptimalChoiceTopology {
            val redis = root["redis"] as? Map<*, *>
            val shutdown = root["shutdown-redirect"] as? Map<*, *>
            val prefixOverride = Configuration.OPTIMAL_CHOICE_REDIS_PREFIX.orElse(null)
            val prefix =
                prefixOverride?.takeIf { it.isNotBlank() }
                    ?: text(redis?.get("prefix"), DEFAULT_PREFIX)
            return OptimalChoiceTopology(
                groups = GroupParser().parse(root["groups"]),
                friendCap = positive(root["friend-cap"], DEFAULT_FRIEND_CAP),
                heartbeatSeconds = positive(redis?.get("heartbeat-seconds"), DEFAULT_HEARTBEAT_SECONDS),
                redis =
                    RedisConnectionConfig.of(
                        prefix,
                        positive(redis?.get("load-ttl-seconds"), DEFAULT_LOAD_TTL_SECONDS),
                        positive(redis?.get("sticky-ttl-seconds"), DEFAULT_STICKY_TTL_SECONDS),
                    ),
                shutdownRedirectEnabled = bool(shutdown?.get("enabled"), true),
                shutdownRedirectGroup = text(shutdown?.get("group"), ""),
                shutdownRedirectServer = text(shutdown?.get("server"), ""),
            )
        }

        private fun defaults(): OptimalChoiceTopology {
            val prefix =
                Configuration.OPTIMAL_CHOICE_REDIS_PREFIX.orElse(DEFAULT_PREFIX).ifBlank { DEFAULT_PREFIX }
            return OptimalChoiceTopology(
                groups = GroupParser().defaults(),
                friendCap = DEFAULT_FRIEND_CAP,
                heartbeatSeconds = DEFAULT_HEARTBEAT_SECONDS,
                redis = RedisConnectionConfig.of(prefix, DEFAULT_LOAD_TTL_SECONDS, DEFAULT_STICKY_TTL_SECONDS),
                shutdownRedirectEnabled = true,
                shutdownRedirectGroup = "",
                shutdownRedirectServer = "",
            )
        }

        private fun positive(
            raw: Any?,
            fallback: Int,
        ): Int {
            val value =
                when (raw) {
                    is Number -> raw.toInt()
                    is String -> raw.toIntOrNull()
                    else -> null
                }
            return if (value != null && value > 0) value else fallback
        }

        private fun text(
            raw: Any?,
            fallback: String,
        ): String {
            val value = raw?.toString()?.trim().orEmpty()
            return value.ifBlank { fallback }
        }

        private fun bool(
            raw: Any?,
            fallback: Boolean,
        ): Boolean {
            return when (raw) {
                is Boolean -> raw
                is String -> raw.equals("true", ignoreCase = true)
                else -> fallback
            }
        }
    }
}
