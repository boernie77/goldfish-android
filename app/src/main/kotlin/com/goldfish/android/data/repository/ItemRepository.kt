package com.goldfish.android.data.repository

import com.goldfish.android.data.SettingsDataStore
import com.goldfish.android.data.api.ApiCache
import com.goldfish.android.data.api.ApiClientProvider
import com.goldfish.android.data.model.*
import kotlinx.coroutines.flow.first
import com.goldfish.android.data.model.CastMember
import com.goldfish.android.data.trickplay.TrickplayFrame
import com.goldfish.android.data.trickplay.TrickplayParser
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

sealed class Result<out T> {
    data class Success<T>(val data: T) : Result<T>()
    data class Error(val message: String) : Result<Nothing>()
}

/** Ergebnis von [ItemRepository.searchAcrossLibraries]: Treffer der
 *  Standardsuche (ganze Woerter) plus die Anzahl zusaetzlicher Treffer,
 *  die searchMode=fuzzy liefern wuerde (X-Fuzzy-Extra-Count-Header). */
data class SearchResult(val items: List<Item>, val fuzzyExtraCount: Int)

@Singleton
class ItemRepository @Inject constructor(
    private val apiClientProvider: ApiClientProvider,
    private val cache: ApiCache,
    private val offlineRepository: OfflineRepository,
    private val settingsDataStore: SettingsDataStore,
    private val downloadRepository: DownloadRepository,
    private val imageCache: com.goldfish.android.data.cache.ImageCache
) {
    /**
     * Wird emitted nachdem eine Mutation auf einem Item stattgefunden hat
     * (Watched, Favorite, Resume). DetailViewModel observt das, um seinen
     * State frisch zu halten — wichtig für den Resume-Dialog nach Player-Close.
     */
    private val _itemUpdated = MutableSharedFlow<Int>(extraBufferCapacity = 8)
    val itemUpdated: SharedFlow<Int> = _itemUpdated.asSharedFlow()

    private suspend inline fun <T : Any> cached(
        key: String,
        ttlMs: Long = 30_000L,
        crossinline fetch: suspend () -> Result<T>
    ): Result<T> {
        cache.get<T>(key)?.let { return Result.Success(it) }
        val r = fetch()
        if (r is Result.Success) cache.put(key, r.data, ttlMs)
        return r
    }

    suspend fun getHome(): Result<HomeResponse> = cached("home") {
        try {
            val response = apiClientProvider.api.getHome()
            if (response.isSuccessful) Result.Success(response.body() ?: HomeResponse())
            else Result.Error("HTTP ${response.code()}")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { Result.Error(e.message ?: "Unbekannter Fehler") }
    }

    suspend fun getLibraries(): Result<List<Library>> {
        // Backfill bei jedem Call anstossen (nicht nur bei Cache-Miss), damit
        // bestehende Legacy-Downloads zuverlaessig nachgezogen werden, sobald
        // der ApiClient erreichbar ist. triggerBackfill() ist re-entrancy-
        // sicher (skippt wenn schon laeuft).
        try { downloadRepository.triggerBackfill() } catch (_: Exception) {}
        return cached("libraries", ttlMs = 5 * 60_000L) {
            try {
                val response = apiClientProvider.api.getLibraries()
                if (response.isSuccessful) {
                    val libs = response.body() ?: emptyList()
                    try { offlineRepository.cacheLibraries(libs) } catch (_: Exception) {}
                    Result.Success(libs)
                }
                else Result.Error("HTTP ${response.code()}")
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { Result.Error(e.message ?: "Unbekannter Fehler") }
        }
    }

    suspend fun getRandomItem(
        libraryId: Int? = null,
        folder: String? = null,
        watched: String? = null,
        libraryIds: List<Int>? = null,  // mehrere Libraries (virtuelle Zusammenlegung)
        playlistId: String? = null      // "any" oder Playlist-ID (Zufall aus Playlists, nur online)
    ): Item? {
        if (playlistId != null) {
            return try {
                val response = apiClientProvider.api.getRandomItem(playlistId = playlistId)
                if (response.isSuccessful) response.body() else null
            } catch (e: Exception) { null }
        }
        // Offline-Mode: rein aus DB picken (kein Server-Call, kein DNS-Lookup).
        val offline = try { settingsDataStore.settings.first().offlineOnly } catch (_: Exception) { false }
        if (offline) {
            // Mehrere Libs offline: zufällig aus einem der Pools wählen
            if (!libraryIds.isNullOrEmpty()) {
                val allItems = libraryIds.flatMap { id ->
                    try { offlineRepository.items(id) } catch (_: Exception) { emptyList() }
                }
                return allItems.randomOrNull()
            }
            return offlineRepository.randomItem(libraryId = libraryId, folder = folder)
        }
        val ids = when {
            !libraryIds.isNullOrEmpty() -> libraryIds
            libraryId != null -> listOf(libraryId)
            else -> null
        }
        return try {
            val response = apiClientProvider.api.getRandomItem(ids, folder, watched)
            if (response.isSuccessful) response.body() else null
        } catch (e: Exception) { null }
    }

    /** Globale Suche ueber ALLE Server-Libraries — wird von der App-weiten
     *  Suchfunktion verwendet. Ohne libraryId-Filter durchsucht der Server
     *  alle Libs, auf die der eingeloggte User Zugriff hat.
     *
     *  Liest zusaetzlich den X-Fuzzy-Extra-Count-Header aus (wie der
     *  Browser, siehe api.js fetchItemsWithMeta) — Anzahl zusaetzlicher
     *  Treffer, die searchMode=fuzzy liefern wuerde, fuer den
     *  "N weitere Treffer"-Button. */
    suspend fun searchAcrossLibraries(query: String): Result<SearchResult> {
        if (query.isBlank()) return Result.Success(SearchResult(emptyList(), 0))
        return try {
            val response = apiClientProvider.api.getItems(search = query)
            if (response.isSuccessful) {
                val extraCount = response.headers()["X-Fuzzy-Extra-Count"]?.toIntOrNull() ?: 0
                Result.Success(SearchResult(response.body() ?: emptyList(), extraCount))
            } else Result.Error("HTTP ${response.code()}")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { Result.Error(e.message ?: "Unbekannter Fehler") }
    }

    /** Fuzzy-Nachladen fuer den "N weitere Treffer"-Button (searchMode=fuzzy,
     *  schliesst FTS5-Praefix-Treffer ein). Ungecacht, wie searchAcrossLibraries. */
    suspend fun searchAcrossLibrariesFuzzy(query: String): Result<List<Item>> {
        if (query.isBlank()) return Result.Success(emptyList())
        return try {
            val response = apiClientProvider.api.getItems(search = query, searchMode = "fuzzy")
            if (response.isSuccessful) Result.Success(response.body() ?: emptyList())
            else Result.Error("HTTP ${response.code()}")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { Result.Error(e.message ?: "Unbekannter Fehler") }
    }

    suspend fun getItems(
        libraryId: Int? = null,
        folder: String? = null,
        sort: String? = null,
        dir: String? = null,
        search: String? = null,
        watched: String? = null,
        favorite: String? = null,
        bucket: List<String>? = null,
        genre: List<String>? = null,
        libraryIds: List<Int>? = null,   // mehrere Libraries (virtuelle Zusammenlegung)
        personId: Long? = null           // Person-Filter (aufgegliederte Trefferanzeige)
    ): Result<List<Item>> {
        val effectiveIds = when {
            !libraryIds.isNullOrEmpty() -> libraryIds
            libraryId != null -> listOf(libraryId)
            else -> null
        }
        // Bei aktiver Suche oder Person-Filter kein Cache
        val key = if (!search.isNullOrBlank() || personId != null) null
        else "items:${effectiveIds?.joinToString(",")}:$folder:$sort:$dir:$watched:$favorite:${bucket?.joinToString(",")}:${genre?.joinToString(",")}"

        if (key != null) cache.get<List<Item>>(key)?.let { return Result.Success(it) }
        return try {
            val response = apiClientProvider.api.getItems(effectiveIds, folder, sort, dir, search, watched, favorite, bucket, genre, personId)
            if (response.isSuccessful) {
                val data = response.body() ?: emptyList()
                if (key != null) cache.put(key, data)
                Result.Success(data)
            } else Result.Error("HTTP ${response.code()}")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.Error(e.message ?: "Unbekannter Fehler") }
    }

    /** GET /api/items?genreSearch= (Server ab 1.5.12): Filme/Serien, deren TMDB-Genre mit
     *  dem Begriff beginnt, gleicher Library-/Folder-Scope wie die Titelsuche. Nur ab
     *  3 Zeichen, ungecacht, leere Liste bei Fehler (Sektion verschwindet einfach). */
    suspend fun searchGenre(query: String, libraryId: Int? = null, folder: String? = null, libraryIds: List<Int>? = null): List<Item> {
        val q = query.trim()
        if (q.length < 3) return emptyList()
        val ids = when {
            !libraryIds.isNullOrEmpty() -> libraryIds
            libraryId != null -> listOf(libraryId)
            else -> null
        }
        return try {
            val response = apiClientProvider.api.getItems(
                libraryIds = ids, folder = folder, sort = "title", dir = "asc", genreSearch = q
            )
            if (response.isSuccessful) response.body() ?: emptyList() else emptyList()
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { emptyList() }
    }

    /** GET /api/search/people (Server v1.4.22, aufgegliederte Trefferanzeige).
     *  Liefert Schauspieler-Treffer fuer denselben Suchbegriff wie [getItems],
     *  gescoped auf dieselbe Library/Folder — separat, weil /api/items seit
     *  1.4.22 NUR noch den Titel matcht. Ungecacht (wie Item-Suche), leere
     *  Liste bei Fehler (Section verschwindet einfach, kein harter Fehler).
     *  Server liefert selbst leer bei Term < 3 Zeichen — wir gaten schon
     *  clientseitig, um den Call ganz zu sparen (Pendant zum 2-Zeichen-
     *  Debounce-Minimum bei /api/items). */
    suspend fun searchPeople(query: String, libraryId: Int? = null, folder: String? = null): List<PersonSearchResult> {
        if (query.trim().length < 3) return emptyList()
        return try {
            val response = apiClientProvider.api.searchPeople(query.trim(), libraryId, folder)
            if (response.isSuccessful) response.body() ?: emptyList() else emptyList()
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { emptyList() }
    }

    /** Markiert ein Item server-seitig als "zuletzt gespielt"
     *  (POST /api/items/{id}/played → user_item_state.last_played_at = now).
     *  Wie der Browser beim Player-Open. Invalidiert die Items-/Home-Caches,
     *  damit die Online-Sortierung "Zuletzt gespielt" das Video sofort zeigt.
     *  Fire-and-forget — Fehler (z.B. offline) werden geschluckt. */
    suspend fun markPlayed(id: Int) {
        try {
            val response = apiClientProvider.api.markPlayed(id)
            if (response.isSuccessful) {
                cache.invalidate("items:")
                cache.invalidate("home")
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { /* offline o.ä. — egal */ }
    }

    /** Serie der Folge aus „Als naechstes" ausblenden (pro Konto, nur Ansicht).
     *  404 heisst: keine Serienfolge. Home-Cache invalidieren, damit der
     *  naechste Reload den Serverstand holt. */
    suspend fun hideNextUp(itemId: Int): Result<Unit> {
        return try {
            val response = apiClientProvider.api.hideNextUp(itemId)
            if (response.isSuccessful) {
                cache.invalidate("home")
                Result.Success(Unit)
            } else if (response.code() == 404) Result.Error("Keine Serienfolge")
            else Result.Error("HTTP ${response.code()}")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { Result.Error(e.message ?: "Unbekannter Fehler") }
    }

    /** Item (inkl. Datei) auf dem Server löschen. Admin-only serverseitig. */
    suspend fun deleteItem(id: Int, deleteFile: Boolean = true): Result<Unit> {
        return try {
            val response = apiClientProvider.api.deleteItem(id, deleteFile)
            if (response.isSuccessful) {
                cache.invalidate("items:")
                cache.invalidate("item:$id")
                cache.invalidate("home")
                _itemUpdated.tryEmit(id)
                Result.Success(Unit)
            } else Result.Error("HTTP ${response.code()}")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { Result.Error(e.message ?: "Unbekannter Fehler") }
    }

    /** Cache für ein einzelnes Item invalidieren — zwingt nächsten getItem-Call zum Refetch. */
    fun invalidateItem(itemId: Int) {
        cache.invalidate("item:$itemId")
    }

    suspend fun getItem(id: Int): Result<Item> = cached("item:$id") {
        try {
            val response = apiClientProvider.api.getItem(id)
            if (response.isSuccessful) {
                response.body()?.let { Result.Success(it) } ?: Result.Error("Item nicht gefunden")
            } else Result.Error("HTTP ${response.code()}")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.Error(e.message ?: "Unbekannter Fehler") }
    }

    // Playback NICHT cachen — Server-Sessions, immer frische Info
    suspend fun getPlayback(id: Int, mode: String? = null, profile: String? = null): Result<PlaybackInfo> {
        return try {
            val response = apiClientProvider.api.getPlayback(id, mode, profile)
            if (response.isSuccessful) {
                response.body()?.let { Result.Success(it) } ?: Result.Error("Keine Playback-Info")
            } else Result.Error("HTTP ${response.code()}")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.Error(e.message ?: "Unbekannter Fehler") }
    }

    suspend fun setWatched(id: Int, watched: Boolean): Result<Unit> {
        // Lokalen Download-Snapshot sofort nachziehen (auch offline gewollt).
        try { downloadRepository.updateCachedWatched(id, watched) } catch (_: Exception) {}
        return try {
            val response = apiClientProvider.api.setWatched(id, WatchedRequest(watched))
            if (response.isSuccessful) {
                cache.invalidate("items:")
                cache.invalidate("item:$id")
                cache.invalidate("home")
                cache.invalidate("seasons:")
                _itemUpdated.tryEmit(id)
                Result.Success(Unit)
            } else Result.Error("HTTP ${response.code()}")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.Error(e.message ?: "Unbekannter Fehler") }
    }

    suspend fun setFavorite(id: Int, favorite: Boolean): Result<Unit> {
        return try {
            val response = apiClientProvider.api.setFavorite(id, FavoriteRequest(favorite))
            if (response.isSuccessful) {
                cache.invalidate("items:")
                cache.invalidate("item:$id")
                _itemUpdated.tryEmit(id)
                Result.Success(Unit)
            } else Result.Error("HTTP ${response.code()}")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.Error(e.message ?: "Unbekannter Fehler") }
    }

    /** Holt die Resume-Position über den separaten /resume-Endpoint
     *  (Item-JSON enthält das Feld nicht). */
    suspend fun getResumePosition(id: Int): Double {
        return try {
            val response = apiClientProvider.api.getResume(id)
            if (response.isSuccessful) response.body()?.positionSec ?: 0.0
            else 0.0
        } catch (e: Exception) { 0.0 }
    }

    suspend fun setResume(id: Int, positionSec: Double): Result<Unit> {
        return try {
            val response = apiClientProvider.api.setResume(id, ResumeRequest(positionSec))
            if (response.isSuccessful) {
                cache.invalidate("item:$id")
                cache.invalidate("home")
                _itemUpdated.tryEmit(id)
                Result.Success(Unit)
            } else Result.Error("HTTP ${response.code()}")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.Error(e.message ?: "Unbekannter Fehler") }
    }

    suspend fun getFolders(libraryId: Int, parent: String? = null, images: Boolean = false): Result<List<FolderItem>> {
        val base = if (parent.isNullOrBlank()) "folders:$libraryId" else "folders:$libraryId:$parent"
        val cacheKey = if (images) "$base#img" else base
        return cached(cacheKey, ttlMs = 60_000L) {
            try {
                val response = apiClientProvider.api.getFolders(libraryId, parent, if (images) "1" else null)
                if (response.isSuccessful) {
                    val folders = response.body() ?: emptyList()
                    // Folder-Cache (Room) nur fuer Top-Level — Subfolders sind
                    // nicht offline-relevant (gibt's nur fuer Server-Lib-Drilldown).
                    if (parent.isNullOrBlank()) {
                        try { offlineRepository.cacheFolders(libraryId, folders) } catch (_: Exception) {}
                    }
                    // Show-Poster mit-cachen, damit sie im Offline-Mode auf
                    // den Folder-Kacheln erscheinen (statt Episoden-Thumb).
                    try {
                        val base = settingsDataStore.settings.first().serverUrl.trimEnd('/')
                        val urls = folders.mapNotNull { f ->
                            f.metadataId?.takeIf { it > 0 }?.let { "$base/api/poster/metadata/$it" }
                        }
                        imageCache.cacheAll(urls)
                    } catch (_: Exception) {}
                    Result.Success(folders)
                }
                else Result.Error("HTTP ${response.code()}")
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.Error(e.message ?: "Unbekannter Fehler") }
        }
    }

    suspend fun setFolderDrilldown(libraryId: Int, folder: String, drilldown: Boolean): Result<Unit> {
        return try {
            val response = apiClientProvider.api.setFolderDrilldown(
                libraryId,
                com.goldfish.android.data.model.FolderDrilldownRequest(folder = folder, drilldown = drilldown)
            )
            if (response.isSuccessful) {
                // Folder-Cache invalidieren (Prefix-Match deckt sowohl
                // "folders:$libraryId" als auch "folders:$libraryId:<parent>" ab),
                // sonst kommt der alte drilldown-Wert zurueck.
                cache.invalidate("folders:$libraryId")
                Result.Success(Unit)
            } else Result.Error("HTTP ${response.code()}")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            Result.Error(e.message ?: "Unbekannter Fehler")
        }
    }

    suspend fun getItemVariants(itemId: Int): Result<List<Item>> {
        return try {
            val response = apiClientProvider.api.getItemVariants(itemId)
            if (response.isSuccessful) Result.Success(response.body() ?: emptyList())
            else Result.Error("HTTP ${response.code()}")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.Error(e.message ?: "Unbekannter Fehler") }
    }

    /** Bilder direkt in `folder` ("" = Wurzel) einer Bilder-Bibliothek. */
    suspend fun getLibraryImages(libraryId: Int, folder: String?): Result<List<com.goldfish.android.data.model.ImageItem>> =
        cached("images:$libraryId:${folder.orEmpty()}", ttlMs = 60_000L) {
            try {
                val response = apiClientProvider.api.getLibraryImages(libraryId, folder.orEmpty())
                if (response.isSuccessful) Result.Success(response.body() ?: emptyList())
                else Result.Error("HTTP ${response.code()}")
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.Error(e.message ?: "Unbekannter Fehler") }
        }

    suspend fun getLibraryStats(libraryId: Int, folder: String? = null): Result<LibraryStats> =
        cached("libstats:$libraryId:${folder.orEmpty()}", ttlMs = 60_000L) {
            try {
                val response = apiClientProvider.api.getLibraryStats(libraryId, folder)
                if (response.isSuccessful) Result.Success(response.body() ?: LibraryStats())
                else Result.Error("HTTP ${response.code()}")
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.Error(e.message ?: "Unbekannter Fehler") }
        }

    suspend fun getSeasons(libraryId: Int, folder: String, forceRefresh: Boolean = false): Result<SeasonResponse> {
        if (forceRefresh) {
            // In-Memory + Server-TMDB-Cache invalidieren. folder-Cache (60s)
            // wird auch geleert, weil ein manueller Match im Browser auch die
            // Folder-Poster-Zuordnung aendert.
            cache.invalidate("seasons:$libraryId:$folder")
            cache.invalidate("folders:$libraryId")
        }
        return cached("seasons:$libraryId:$folder", ttlMs = 5 * 60_000L) {
            try {
                val response = apiClientProvider.api.getSeasons(libraryId, folder, refresh = if (forceRefresh) true else null)
                if (response.isSuccessful) {
                    val body = response.body() ?: SeasonResponse()
                    // Persistent ablegen + Bild-URLs vorladen. Ohne diesen
                    // Cache zeigt der Offline-Mode in der Staffel-Ansicht
                    // keine Bilder (TMDB-URLs gehen direkt nach
                    // image.tmdb.org, nicht ueber Server-Proxy).
                    try { offlineRepository.cacheSeasons(libraryId, folder, body) } catch (_: Exception) {}
                    try {
                        val urls = mutableListOf<String>()
                        body.show?.posterPath?.let { urls += "https://image.tmdb.org/t/p/w342$it" }
                        body.show?.backdropPath?.let { urls += "https://image.tmdb.org/t/p/w780$it" }
                        body.seasons.forEach { s ->
                            s.posterPath?.let { urls += "https://image.tmdb.org/t/p/w342$it" }
                            s.episodes.forEach { ep ->
                                ep.stillPath?.let { urls += "https://image.tmdb.org/t/p/w300$it" }
                            }
                        }
                        if (urls.isNotEmpty()) imageCache.cacheAll(urls)
                    } catch (_: Exception) {}
                    Result.Success(body)
                }
                else Result.Error("HTTP ${response.code()}")
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.Error(e.message ?: "Unbekannter Fehler") }
        }
    }

    suspend fun getCollections(): Result<List<MediaCollection>> = cached("collections", ttlMs = 60_000L) {
        try {
            val response = apiClientProvider.api.getCollections()
            if (response.isSuccessful) Result.Success(response.body() ?: emptyList())
            else Result.Error("HTTP ${response.code()}")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.Error(e.message ?: "Unbekannter Fehler") }
    }

    /** Ermittler-Katalog (Tatort) zu einem Serien-Ordner. Fehler/alte Server
     *  → Result.Error, der Aufrufer zeigt dann schlicht nichts an. */
    suspend fun getCatalog(libraryId: Int, folder: String, team: String? = null): Result<CatalogResponse> =
        cached("catalog:$libraryId:$folder:${team.orEmpty()}", ttlMs = 60_000L) {
            try {
                val response = apiClientProvider.api.getCatalog(libraryId, folder, team)
                if (response.isSuccessful) Result.Success(response.body() ?: CatalogResponse())
                else Result.Error("HTTP ${response.code()}")
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.Error(e.message ?: "Unbekannter Fehler") }
        }

    suspend fun getCollectionItems(collectionId: Int): Result<List<MediaCollectionPart>> =
        cached("collection:$collectionId", ttlMs = 60_000L) {
            try {
                val response = apiClientProvider.api.getCollectionItems(collectionId)
                if (response.isSuccessful) Result.Success(response.body() ?: emptyList())
                else Result.Error("HTTP ${response.code()}")
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.Error(e.message ?: "Unbekannter Fehler") }
        }

    suspend fun getPlaylists(kind: String? = null): Result<List<Playlist>> =
        cached("playlists:${kind.orEmpty()}", ttlMs = 30_000L) {
            try {
                val response = apiClientProvider.api.getPlaylists(kind)
                if (response.isSuccessful) Result.Success(response.body() ?: emptyList())
                else Result.Error("HTTP ${response.code()}")
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.Error(e.message ?: "Unbekannter Fehler") }
        }

    suspend fun getPlaylistItems(playlistId: Int): Result<List<Item>> =
        cached("playlist:$playlistId", ttlMs = 30_000L) {
            try {
                val response = apiClientProvider.api.getPlaylistItems(playlistId)
                if (response.isSuccessful) Result.Success(response.body() ?: emptyList())
                else Result.Error("HTTP ${response.code()}")
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.Error(e.message ?: "Unbekannter Fehler") }
        }

    suspend fun createPlaylist(name: String, kind: String = "video"): Result<Playlist> {
        return try {
            val response = apiClientProvider.api.createPlaylist(CreatePlaylistRequest(name, kind))
            if (response.isSuccessful) {
                response.body()?.let {
                    cache.invalidate("playlists")
                    Result.Success(it)
                } ?: Result.Error("Keine Antwort")
            } else Result.Error("HTTP ${response.code()}")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.Error(e.message ?: "Unbekannter Fehler") }
    }

    /** Fuegt ein Item einer Playlist hinzu. `Result.Success(true)` = neu
     *  hinzugefuegt, `Result.Success(false)` = war schon drin (kein Fehler,
     *  Server-Konvention, Aufrufer zeigt dann "bereits enthalten"). */
    suspend fun addPlaylistItem(playlistId: Int, itemId: Int): Result<Boolean> {
        return try {
            val response = apiClientProvider.api.addPlaylistItem(playlistId, AddPlaylistItemRequest(itemId))
            if (response.isSuccessful) {
                cache.invalidate("playlist:$playlistId")
                cache.invalidate("playlists")
                Result.Success(response.body()?.added ?: false)
            } else Result.Error("HTTP ${response.code()}")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { Result.Error(e.message ?: "Unbekannter Fehler") }
    }

    suspend fun deletePlaylist(playlistId: Int): Result<Unit> {
        return try {
            val response = apiClientProvider.api.deletePlaylist(playlistId)
            if (response.isSuccessful) {
                cache.invalidate("playlists")
                cache.invalidate("playlist:$playlistId")
                Result.Success(Unit)
            } else Result.Error("HTTP ${response.code()}")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.Error(e.message ?: "Unbekannter Fehler") }
    }

    suspend fun getMetadataCast(metadataId: Int): List<CastMember> {
        val key = "cast:$metadataId"
        cache.get<List<CastMember>>(key)?.let { return it }
        return try {
            val response = apiClientProvider.api.getMetadataCast(metadataId)
            if (!response.isSuccessful) return emptyList()
            val cast = response.body() ?: emptyList()
            cache.put(key, cast, ttlMs = 60 * 60 * 1000L)
            cast
        } catch (e: Exception) { emptyList() }
    }

    fun getPersonProfileUrl(tmdbId: Int, baseUrl: String): String {
        return "${baseUrl.trimEnd('/')}/api/person/$tmdbId/profile"
    }

    suspend fun getTrickplayFrames(itemId: Int): List<TrickplayFrame> {
        val key = "trickplay:$itemId"
        cache.get<List<TrickplayFrame>>(key)?.let { return it }
        return try {
            val response = apiClientProvider.api.getTrickplayVtt(itemId)
            if (!response.isSuccessful) return emptyList()
            val vtt = response.body()?.string() ?: return emptyList()
            val frames = TrickplayParser.parse(vtt)
            // Lange TTL: VTT ändert sich praktisch nicht mehr, sobald einmal generiert
            cache.put(key, frames, ttlMs = 60 * 60 * 1000L)
            frames
        } catch (e: Exception) { emptyList() }
    }

    fun getTrickplaySpriteUrl(itemId: Int, sprite: String, baseUrl: String): String {
        return "${baseUrl.trimEnd('/')}/api/trickplay/$itemId/$sprite"
    }

    fun getThumbnailUrl(itemId: Int, baseUrl: String): String {
        return "${baseUrl.trimEnd('/')}api/thumb/$itemId"
    }

    fun getPosterUrl(metadataId: Int, baseUrl: String): String {
        return "${baseUrl.trimEnd('/')}api/poster/metadata/$metadataId"
    }

    fun getAlbumCoverUrl(albumId: Int, baseUrl: String): String {
        return "${baseUrl.trimEnd('/')}/api/poster/album/$albumId"
    }

    /** Activity-Log-Parity, bisher nur vom Musik-Player genutzt (siehe
     *  MusicPlaybackService) — best-effort, Fehler werden geschluckt. */
    suspend fun reportPlaybackStart(itemId: Int) {
        try { apiClientProvider.api.playbackStart(itemId) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { /* best-effort */ }
    }

    suspend fun reportPlaybackStop(itemId: Int, reason: String, positionSec: Double, durationSec: Double) {
        try {
            apiClientProvider.api.playbackStop(itemId, PlaybackStopRequest(reason, positionSec, durationSec))
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { /* best-effort */ }
    }

    /** Nächste Folge DERSELBEN Serie — bewusst der Server-Endpoint
     *  (GET api/items/{id}/next-episode) statt einer clientseitig
     *  nachgebauten Serien-Hierarchie: Staffelwechsel, Doppelfolgen,
     *  Auflösungsvarianten und die Bibliotheks-/Altersfreigabe-Prüfung
     *  entscheidet der Server (store.NextEpisodeCandidates).
     *  `null` = letzte Folge der Serie, kein Serien-Item oder ein Fehler —
     *  in allen drei Fällen zeigt der Player schlicht keinen Hinweis. */
    suspend fun getNextEpisode(itemId: Int): Item? {
        return try {
            val response = apiClientProvider.api.getNextEpisode(itemId)
            if (response.isSuccessful) response.body()?.next else null
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { null }
    }

    /** Pro-Konto-Schalter "Nächste Folge automatisch starten". Fehler (z. B.
     *  alter Serverstand ohne den Endpoint) → false = bisheriges Verhalten;
     *  ohne Zutun des Users darf nichts automatisch starten. */
    suspend fun getAutoplayNext(): Boolean {
        return try {
            val response = apiClientProvider.api.getPlaybackPreferences()
            if (response.isSuccessful) response.body()?.autoplayNext == true else false
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { false }
    }

    /** Setzt den Pro-Konto-Schalter. true = Server hat bestätigt (204). */
    suspend fun setAutoplayNext(enabled: Boolean): Boolean {
        return try {
            apiClientProvider.api.setPlaybackPreferences(PlaybackPreferences(autoplayNext = enabled)).isSuccessful
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { false }
    }
}
