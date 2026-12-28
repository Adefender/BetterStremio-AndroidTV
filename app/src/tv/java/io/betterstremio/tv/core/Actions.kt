package io.betterstremio.tv.core

import com.stremio.core.Field
import com.stremio.core.models.CatalogWithFilters
import com.stremio.core.models.CatalogsWithExtra
import com.stremio.core.models.LibraryWithFilters
import com.stremio.core.models.MetaDetails
import com.stremio.core.models.Player
import com.stremio.core.runtime.msg.Action
import com.stremio.core.runtime.msg.ActionCatalogWithFilters
import com.stremio.core.runtime.msg.ActionCatalogsWithExtra
import com.stremio.core.runtime.msg.ActionCtx
import com.stremio.core.runtime.msg.ActionLibraryWithFilters
import com.stremio.core.runtime.msg.ActionLink
import com.stremio.core.runtime.msg.ActionLoad
import com.stremio.core.runtime.msg.ActionMetaDetails
import com.stremio.core.runtime.msg.ActionPlayer
import com.stremio.core.runtime.msg.ActionStreamingServer
import com.stremio.core.runtime.msg.Range
import com.stremio.core.types.addon.ExtraValue
import com.stremio.core.types.addon.ResourcePath
import com.stremio.core.types.addon.ResourceRequest
import com.stremio.core.types.resource.MetaItemPreview
import com.stremio.core.types.resource.Stream
import com.stremio.core.types.resource.Video
import pbandk.wkt.Empty

/** Short ways to send the core the actions the screens need. */
object Actions {
    private fun load(args: ActionLoad.Args<*>) = Action(type = Action.Type.Load(ActionLoad(args = args)))
    private fun ctx(args: ActionCtx.Args<*>) = StremioCore.dispatch(Action(type = Action.Type.Ctx(ActionCtx(args = args))))

    fun unload(field: Field) = StremioCore.dispatch(Action(type = Action.Type.Unload(Action.ActionUnload())), field)

    // Account

    fun loadAuthLink() = StremioCore.dispatch(load(ActionLoad.Args.Link(Empty())), Field.AUTH_LINK)
    fun readAuthLink() = StremioCore.dispatch(
        Action(type = Action.Type.Link(ActionLink(args = ActionLink.Args.ReadData(Empty())))),
        Field.AUTH_LINK,
    )

    fun logout() = ctx(ActionCtx.Args.Logout(Empty()))
    fun syncLibrary() = ctx(ActionCtx.Args.SyncLibraryWithApi(Empty()))
    fun pullAddons() = ctx(ActionCtx.Args.PullAddonsFromApi(Empty()))
    fun pullNotifications() = ctx(ActionCtx.Args.PullNotifications(Empty()))

    // Library

    fun addToLibrary(meta: MetaItemPreview) = ctx(ActionCtx.Args.AddToLibrary(meta))
    fun removeFromLibrary(id: String) = ctx(ActionCtx.Args.RemoveFromLibrary(id))
    fun rewind(id: String) = ctx(ActionCtx.Args.RewindLibraryItem(id))
    fun markItemWatched(id: String, watched: Boolean) =
        ctx(ActionCtx.Args.LibraryItemMarkAsWatched(ActionCtx.LibraryItemMarkAsWatched(id = id, isWatched = watched)))

    // Board (Home)

    fun loadBoard() = StremioCore.dispatch(
        load(ActionLoad.Args.CatalogsWithExtra(CatalogsWithExtra.Selected(type = null, extra = emptyList()))),
        Field.BOARD,
    )

    fun loadBoardRange(start: Int, end: Int) = StremioCore.dispatch(
        Action(type = Action.Type.CatalogsWithExtra(ActionCatalogsWithExtra(args = ActionCatalogsWithExtra.Args.LoadRange(Range(start = start, end = end))))),
        Field.BOARD,
    )

    fun loadBoardNextPage(index: Int) = StremioCore.dispatch(
        Action(type = Action.Type.CatalogsWithExtra(ActionCatalogsWithExtra(args = ActionCatalogsWithExtra.Args.LoadNextPage(index)))),
        Field.BOARD,
    )

    fun loadContinueWatching() = StremioCore.dispatch(
        load(ActionLoad.Args.LibraryWithFilters(LibraryWithFilters.Selected(request = LibraryWithFilters.LibraryRequest(type = null, sort = LibraryWithFilters.Sort.LAST_WATCHED, page = 1)))),
        Field.CONTINUE_WATCHING,
    )

    // Search

    fun search(query: String) = StremioCore.dispatch(
        load(ActionLoad.Args.Search(CatalogsWithExtra.Selected(type = null, extra = listOf(ExtraValue(name = "search", value = query))))),
        Field.SEARCH,
    )

    fun loadSearchRange(start: Int, end: Int) = StremioCore.dispatch(
        Action(type = Action.Type.CatalogsWithExtra(ActionCatalogsWithExtra(args = ActionCatalogsWithExtra.Args.LoadRange(Range(start = start, end = end))))),
        Field.SEARCH,
    )

    // Discover

    /** Cinemeta's popular movies: what Discover opens on. */
    val DEFAULT_DISCOVER = ResourceRequest(
        base = "https://v3-cinemeta.strem.io/manifest.json",
        path = ResourcePath(resource = "catalog", type = "movie", id = "top", extra = emptyList()),
    )

    fun loadDiscover(request: ResourceRequest) = StremioCore.dispatch(
        load(ActionLoad.Args.CatalogWithFilters(CatalogWithFilters.Selected(request = request))),
        Field.DISCOVER,
    )

    fun discoverNextPage() = StremioCore.dispatch(
        Action(type = Action.Type.CatalogWithFilters(ActionCatalogWithFilters(args = ActionCatalogWithFilters.Args.LoadNextPage(Empty())))),
        Field.DISCOVER,
    )

    // Library page

    fun loadLibrary(type: String?, page: Long = 1) = StremioCore.dispatch(
        load(ActionLoad.Args.LibraryWithFilters(LibraryWithFilters.Selected(request = LibraryWithFilters.LibraryRequest(type = type, sort = LibraryWithFilters.Sort.LAST_WATCHED, page = page)))),
        Field.LIBRARY,
    )

    fun libraryNextPage() = StremioCore.dispatch(
        Action(type = Action.Type.LibraryWithFilters(ActionLibraryWithFilters(args = ActionLibraryWithFilters.Args.LoadNextPage(Empty())))),
        Field.LIBRARY,
    )

    // Details

    fun loadMetaDetails(type: String, id: String, videoId: String?) = StremioCore.dispatch(
        load(
            ActionLoad.Args.MetaDetails(
                MetaDetails.Selected(
                    metaPath = ResourcePath(resource = "meta", type = type, id = id, extra = emptyList()),
                    streamPath = videoId?.let { ResourcePath(resource = "stream", type = type, id = it, extra = emptyList()) },
                    guessStreamPath = videoId == null && type != "series",
                ),
            ),
        ),
        Field.META_DETAILS,
    )

    fun markVideoWatched(video: Video, watched: Boolean) = StremioCore.dispatch(
        Action(type = Action.Type.MetaDetails(ActionMetaDetails(args = ActionMetaDetails.Args.MarkVideoAsWatched(ActionMetaDetails.VideoState(video = video, isWatched = watched))))),
        Field.META_DETAILS,
    )

    fun markMetaWatched(watched: Boolean) = StremioCore.dispatch(
        Action(type = Action.Type.MetaDetails(ActionMetaDetails(args = ActionMetaDetails.Args.MarkAsWatched(watched)))),
        Field.META_DETAILS,
    )

    fun markSeasonWatched(season: Int, watched: Boolean) = StremioCore.dispatch(
        Action(type = Action.Type.MetaDetails(ActionMetaDetails(args = ActionMetaDetails.Args.MarkSeasonAsWatched(ActionMetaDetails.MarkSeasonAsWatchedArgs(season = season, watched = watched))))),
        Field.META_DETAILS,
    )

    // Player

    fun loadPlayer(stream: Stream, streamRequest: ResourceRequest?, metaRequest: ResourceRequest?, subtitlesPath: ResourcePath?) =
        StremioCore.dispatch(
            load(ActionLoad.Args.Player(Player.Selected(stream = stream, streamRequest = streamRequest, metaRequest = metaRequest, subtitlesPath = subtitlesPath))),
            Field.PLAYER,
        )

    private fun player(args: ActionPlayer.Args<*>) =
        StremioCore.dispatch(Action(type = Action.Type.Player(ActionPlayer(args = args))), Field.PLAYER)

    fun playerTime(timeMs: Long, durationMs: Long) =
        player(ActionPlayer.Args.TimeChanged(ActionPlayer.PlayerItemState(time = timeMs, duration = durationMs, device = "androidtv")))

    fun playerSeek(timeMs: Long, durationMs: Long) =
        player(ActionPlayer.Args.SeekAction(ActionPlayer.PlayerItemState(time = timeMs, duration = durationMs, device = "androidtv")))

    fun playerVideoParams(params: Player.VideoParams) = player(ActionPlayer.Args.VideoParamsChanged(params))
    fun playerPaused(paused: Boolean) = player(ActionPlayer.Args.PausedChanged(paused))
    fun playerEnded() = player(ActionPlayer.Args.Ended(Empty()))
    fun playerNextVideo() = player(ActionPlayer.Args.NextVideo(Empty()))
    fun playerStreamState(state: Player.StreamState) = player(ActionPlayer.Args.StreamStateChanged(state))

    fun updateSettings(settings: com.stremio.core.types.profile.Profile.Settings) =
        StremioCore.dispatch(Action(type = Action.Type.Ctx(ActionCtx(args = ActionCtx.Args.UpdateSettings(settings)))))

    // Streaming server

    fun reloadStreamingServer() = StremioCore.dispatch(
        Action(type = Action.Type.StreamingServer(ActionStreamingServer(args = ActionStreamingServer.Args.Reload(Empty())))),
        Field.STREAMING_SERVER,
    )
}
