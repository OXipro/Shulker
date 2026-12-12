package io.shulkermc.server.optimalchoice

import com.oxipro.optimalchoice.api.GroupCatalog
import com.oxipro.optimalchoice.api.GroupSettings

class PublishedGroupCatalog(
    private val published: GroupCatalog,
    private val local: GroupCatalog,
) : GroupCatalog {
    override fun group(id: String?): GroupSettings? {
        return published.group(id) ?: local.group(id)
    }

    override fun all(): Collection<GroupSettings> {
        val remote = published.all()
        if (remote.isEmpty()) {
            return local.all()
        }
        return remote
    }
}
