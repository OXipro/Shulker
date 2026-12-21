package io.shulkermc.proxy.api;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Proxy-sided specific API available in any proxy running a
 * Shulker agent. It can be used to interact with proxy-specific
 * components managed by Shulker. Common methods are available
 * in the Cluster API directly.
 */
public abstract class ShulkerProxyAPI {
    private static ShulkerProxyAPI INSTANCE;

    ShulkerProxyAPI() {
        INSTANCE = this;
    }

    /**
     * Gets the shared instance of the API. It is the responsibility
     * of the Agent plugin running alongside to initialize it.
     *
     * @return The shared instance
     */
    public static ShulkerProxyAPI instance() {
        return INSTANCE;
    }

    /**
     * Requests to Agones to shut down this proxy. It may not be
     * performed cleanly.
     * <br>
     * Following this call, there are no execution guarantees.
     */
    abstract public void askShutdown();

    /**
     * Retrieves the list of server names applicable to the provided
     * tag.
     *
     * @param tag Tag to filter
     * @return The list of applicable server names
     */
    abstract public @NotNull Set<String> getServersByTag(@NotNull String tag);

    /**
     * Server names for a tag, ranked by Optimal Choice when it is loaded.
     * Falls back to {@link #getServersByTag(String)} when Optimal Choice is off.
     */
    public @NotNull List<String> rankServersByTag(@NotNull String tag) {
        return new ArrayList<>(getServersByTag(tag));
    }

    /**
     * Picks a server for the given player using the Optimal Choice group
     * whose tag matches {@code tag}. Returns {@code null} when Optimal Choice
     * is not loaded or no server is available.
     */
    public @Nullable String chooseServerByTag(@NotNull UUID playerId, @NotNull String tag) {
        return null;
    }

    /**
     * Picks a server for the given player in the Optimal Choice group
     * {@code groupId}. Returns {@code null} when Optimal Choice is not loaded
     * or no server is available.
     */
    public @Nullable String chooseGroup(@NotNull UUID playerId, @NotNull String groupId) {
        return null;
    }
}
