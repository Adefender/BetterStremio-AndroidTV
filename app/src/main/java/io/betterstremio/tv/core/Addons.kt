package io.betterstremio.tv.core

import com.stremio.core.Field
import com.stremio.core.models.AddonDetails
import com.stremio.core.models.AddonsWithFilters
import com.stremio.core.runtime.msg.Action
import com.stremio.core.runtime.msg.ActionCtx
import com.stremio.core.runtime.msg.ActionLoad
import com.stremio.core.types.addon.AddonDescriptor
import com.stremio.core.types.addon.ResourcePath
import com.stremio.core.types.addon.ResourceRequest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Installing, updating and removing add-ons. The core keeps them in the account, for every device. */
object Addons {
    /** An empty base selects the installed add-ons; an empty type means every type. */
    val INSTALLED = ResourceRequest(base = "", path = ResourcePath(resource = "addon_catalog", type = "", id = "", extra = emptyList()))

    // The core has one add-on lookup at a time.
    private val lookup = Mutex()

    fun show(request: ResourceRequest) = StremioCore.dispatch(
        Action(type = Action.Type.Load(ActionLoad(args = ActionLoad.Args.AddonsWithFilters(AddonsWithFilters.Selected(request = request))))),
        Field.ADDONS,
    )

    /** The add-ons in the list on screen. */
    fun listed(): List<AddonDescriptor> = StremioCore.get(Field.ADDONS, AddonsWithFilters).catalog?.ready?.items.orEmpty()

    fun install(addon: AddonDescriptor) = ctx(ActionCtx.Args.InstallAddon(addon))
    fun uninstall(addon: AddonDescriptor) = ctx(ActionCtx.Args.UninstallAddon(addon))

    private fun ctx(args: ActionCtx.Args<*>) = StremioCore.dispatch(Action(type = Action.Type.Ctx(ActionCtx(args = args))))

    /** Reads the add-on at a manifest address. */
    private suspend fun fetch(url: String): Result<AddonDescriptor> = lookup.withLock {
        StremioCore.dispatch(
            Action(type = Action.Type.Load(ActionLoad(args = ActionLoad.Args.AddonDetails(AddonDetails.Selected(transportUrl = url))))),
            Field.ADDON_DETAILS,
        )
        val answer = withTimeoutOrNull(20_000) {
            StremioCore.version(Field.ADDON_DETAILS)
                .map { StremioCore.get(Field.ADDON_DETAILS, AddonDetails).remoteAddon }
                .first { it != null && it.transportUrl == url && (it.ready != null || it.error != null) }
        }
        Actions.unload(Field.ADDON_DETAILS)
        answer?.ready?.let { Result.success(it) }
            ?: Result.failure(Exception("No add-on answered at that link. Check it and try again."))
    }

    /** Installs from a link, or updates the add-on already installed from it. The result is its name. */
    suspend fun installFrom(link: String): Result<String> {
        val url = manifestUrl(link) ?: return Result.failure(Exception("That isn't an add-on link."))
        val addon = fetch(url).getOrElse { return Result.failure(it) }
        if (addon.manifest.behaviorHints.configurationRequired) {
            return Result.failure(Exception("${addon.manifest.name} has to be configured first. Use the link its page gives you afterwards."))
        }
        install(addon)
        return Result.success(addon.manifest.name)
    }

    /** Its catalogs and name may have changed on its configuration page, at the same address. */
    suspend fun refresh(addon: AddonDescriptor) {
        if (addon.flags?.protected == true) return
        val current = fetch(addon.transportUrl).getOrNull() ?: return
        if (current.manifest != addon.manifest && !current.manifest.behaviorHints.configurationRequired) install(current)
    }
}

/** The manifest's address from what add-on pages offer: stremio:// links, https links, or the page itself. */
internal fun manifestUrl(link: String): String? {
    var url = link.trim().substringBefore('#')
    if (url.isEmpty() || url.any { it.isWhitespace() }) return null
    url = when {
        url.startsWith("stremio://", ignoreCase = true) -> "https://" + url.substring("stremio://".length)
        "://" !in url -> "https://$url"
        else -> url
    }
    if (!Regex("^https?://[^/?]+\\.?[^/?]*(/.*)?$", RegexOption.IGNORE_CASE).matches(url)) return null
    val path = url.substringBefore('?')
    if (path.endsWith("/manifest.json")) return url
    return path.trimEnd('/').removeSuffix("/configure") + "/manifest.json"
}

/** Where the add-on is configured. */
internal fun configureUrl(transportUrl: String) = transportUrl.substringBefore('?').removeSuffix("/manifest.json") + "/configure"
