package io.shulkermc.cluster.api.adapters.kubernetes.utils

import com.agones.dev.sdk.GameServer
import io.shulkermc.cluster.api.adapters.kubernetes.models.AgonesResources
import io.shulkermc.cluster.api.data.KubernetesObjectRef

fun objectRefFromGameServer(gameServer: GameServer): KubernetesObjectRef {
    return KubernetesObjectRef(
        apiVersion = "${AgonesResources.GROUP}/${AgonesResources.VERSION}",
        kind = AgonesResources.GAME_SERVER_KIND,
        namespace = gameServer.objectMeta.namespace,
        name = gameServer.objectMeta.name,
    )
}

fun objectRefFromFleetName(
    fleetNamespace: String,
    fleetName: String,
): KubernetesObjectRef {
    return KubernetesObjectRef(
        apiVersion = "${AgonesResources.GROUP}/${AgonesResources.VERSION}",
        kind = AgonesResources.FLEET_KIND,
        namespace = fleetNamespace,
        name = fleetName,
    )
}
