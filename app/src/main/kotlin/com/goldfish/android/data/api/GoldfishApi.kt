package com.goldfish.android.data.api

import com.goldfish.android.data.model.*
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.*

interface GoldfishApi {

    @POST("api/auth/login")
    suspend fun login(@Body request: LoginRequest): Response<AuthStatus>

    @GET("api/auth/status")
    suspend fun authStatus(): Response<AuthStatus>

    @POST("api/auth/logout")
    suspend fun logout(): Response<Unit>

    @GET("api/home")
    suspend fun getHome(): Response<HomeResponse>

    /** Serie der Folge {id} fuer das eigene Konto aus „Als naechstes"
     *  ausblenden (nur Ansicht; kommt zurueck, sobald man darin weiterschaut).
     *  204 = ok, 404 = keine Serienfolge. Server ab 1.4.50. */
    @POST("api/home/nextup/{id}/hide")
    suspend fun hideNextUp(@Path("id") itemId: Int): Response<Unit>

    @GET("api/libraries")
    suspend fun getLibraries(): Response<List<Library>>

    @GET("api/items")
    suspend fun getItems(
        @Query("libraryId") libraryIds: List<Int>? = null,
        @Query("folder") folder: String? = null,
        @Query("sort") sort: String? = null,
        @Query("dir") dir: String? = null,
        @Query("search") search: String? = null,
        @Query("watched") watched: String? = null,
        @Query("favorite") favorite: String? = null,
        @Query("bucket") bucket: List<String>? = null,
        @Query("genre") genre: List<String>? = null,
        // Person-Filter (aufgegliederte Trefferanzeige, tmdbId aus dem
        // gewaehlten Schauspieler-Ergebnis / Cast-Treffer) — Pendant zum
        // Browser-personFilter (grid.js renderPersonFilterBranch).
        @Query("personId") personId: Long? = null,
        // "fuzzy" schliesst FTS5-Praefix-Treffer ein (z.B. "ring" -> "Ringe"),
        // Standard (null) matcht nur ganze Woerter. Response setzt bei der
        // Standardsuche den Header X-Fuzzy-Extra-Count mit der Anzahl
        // zusaetzlicher Treffer, die der Fuzzy-Modus bringen wuerde.
        @Query("searchMode") searchMode: String? = null,
        // Server ab 1.5.12: Genre-Sektion der Suche (Wortanfang eines TMDB-Genres),
        // getrennt von der Titelsuche (search liefert keine Genre-Treffer mehr).
        @Query("genreSearch") genreSearch: String? = null
    ): Response<List<Item>>

    // Aufgegliederte Trefferanzeige (Server v1.4.22): Schauspieler-Treffer
    // fuer denselben Suchbegriff, separat von /api/items (das seit 1.4.22
    // NUR noch den Titel matcht, keine Cast-Namen mehr). Gleicher
    // Library-/Folder-Scope wie die Item-Suche.
    @GET("api/search/people")
    suspend fun searchPeople(
        @Query("q") q: String,
        @Query("libraryId") libraryId: Int? = null,
        @Query("folder") folder: String? = null
    ): Response<List<PersonSearchResult>>

    @GET("api/items/random")
    suspend fun getRandomItem(
        @Query("libraryId") libraryIds: List<Int>? = null,
        @Query("folder") folder: String? = null,
        @Query("watched") watched: String? = null,
        // "any" = irgendeine Video-Playlist (Playlist-Übersicht), sonst eine konkrete Playlist-ID.
        @Query("playlistId") playlistId: String? = null
    ): Response<Item>

    @GET("api/items/{id}/variants")
    suspend fun getItemVariants(@Path("id") itemId: Int): Response<List<Item>>

    @GET("api/items/{id}")
    suspend fun getItem(@Path("id") id: Int): Response<Item>

    @DELETE("api/items/{id}")
    suspend fun deleteItem(
        @Path("id") id: Int,
        @Query("deleteFile") deleteFile: Boolean = true
    ): Response<Unit>

    @GET("api/playback/{id}")
    suspend fun getPlayback(
        @Path("id") id: Int,
        @Query("mode") mode: String? = null,
        @Query("profile") profile: String? = null
    ): Response<PlaybackInfo>

    @PUT("api/items/{id}/watched")
    suspend fun setWatched(
        @Path("id") id: Int,
        @Body request: WatchedRequest
    ): Response<Unit>

    // Setzt user_item_state.last_played_at = now (Server). Browser ruft das beim
    // Player-Open; ohne den Call erscheint ein in der App gespieltes Video nie
    // in der Online-Sortierung "Zuletzt gespielt".
    @POST("api/items/{id}/played")
    suspend fun markPlayed(@Path("id") id: Int): Response<Unit>

    @PUT("api/items/{id}/favorite")
    suspend fun setFavorite(
        @Path("id") id: Int,
        @Body request: FavoriteRequest
    ): Response<Unit>

    @PUT("api/items/{id}/resume")
    suspend fun setResume(
        @Path("id") id: Int,
        @Body request: ResumeRequest
    ): Response<Unit>

    @GET("api/items/{id}/resume")
    suspend fun getResume(@Path("id") id: Int): Response<ResumeResponse>

    @Streaming
    @GET("api/download/{id}")
    suspend fun downloadItem(@Path("id") id: Int): Response<ResponseBody>

    @GET("api/trickplay/{id}/thumbs.vtt")
    suspend fun getTrickplayVtt(@Path("id") id: Int): Response<ResponseBody>

    @GET("api/metadata/{id}/cast")
    suspend fun getMetadataCast(@Path("id") metadataId: Int): Response<List<CastMember>>

    /** TMDB-Suche via Server-Proxy — fuer lokale Bibliotheken-Anreicherung.
     *  Server erfordert Admin-Login + konfigurierten TMDB-Key. */
    @GET("api/metadata/search")
    suspend fun searchMetadata(
        @Query("q") title: String,
        @Query("type") type: String? = null, // "movie" | "tv"
        @Query("year") year: Int? = null
    ): Response<List<com.goldfish.android.data.model.TmdbSearchResult>>

    @GET("api/libraries/{id}/folders")
    suspend fun getFolders(
        @Path("id") libraryId: Int,
        // Wenn gesetzt: liefert direkte Unterordner dieses Parent-Pfads
        // (Drilldown-Modus). Ohne parent: Top-Level-Folders.
        @Query("parent") parent: String? = null,
        // "1" = Bild-Ordner + imageCount mitliefern (Server 1.6.12+).
        @Query("images") images: String? = null
    ): Response<List<FolderItem>>

    @GET("api/libraries/{id}/images")
    suspend fun getLibraryImages(
        @Path("id") libraryId: Int,
        @Query("folder") folder: String
    ): Response<List<com.goldfish.android.data.model.ImageItem>>

    @PUT("api/libraries/{id}/folders/drilldown")
    suspend fun setFolderDrilldown(
        @Path("id") libraryId: Int,
        @Body body: FolderDrilldownRequest
    ): Response<Unit>

    @GET("api/libraries/{id}/stats")
    suspend fun getLibraryStats(
        @Path("id") libraryId: Int,
        @Query("folder") folder: String? = null
    ): Response<LibraryStats>

    @GET("api/libraries/{id}/seasons")
    suspend fun getSeasons(
        @Path("id") libraryId: Int,
        @Query("folder") folder: String,
        // refresh=true invalidiert den TMDB-Cache auf dem Server vor dem
        // Fetch — wird vom "TMDB neu laden"-Button getriggert nach
        // manueller Korrektur im Browser.
        @Query("refresh") refresh: Boolean? = null
    ): Response<SeasonResponse>

    // Ermittler-Katalog (Tatort, Server ab 1.4.65) — siehe CatalogResponse.
    @GET("api/libraries/{id}/catalog")
    suspend fun getCatalog(
        @Path("id") libraryId: Int,
        @Query("folder") folder: String,
        @Query("team") team: String? = null
    ): Response<CatalogResponse>

    @GET("api/collections")
    suspend fun getCollections(): Response<List<MediaCollection>>

    @GET("api/collections/{id}/items")
    suspend fun getCollectionItems(@Path("id") collectionId: Int): Response<List<MediaCollectionPart>>

    @GET("api/playlists")
    suspend fun getPlaylists(@Query("kind") kind: String? = null): Response<List<Playlist>>

    @GET("api/playlists/{id}/items")
    suspend fun getPlaylistItems(@Path("id") playlistId: Int): Response<List<Item>>

    @POST("api/playlists/{id}/items")
    suspend fun addPlaylistItem(
        @Path("id") playlistId: Int,
        @Body request: AddPlaylistItemRequest
    ): Response<AddPlaylistItemResponse>

    @POST("api/playlists")
    suspend fun createPlaylist(@Body request: CreatePlaylistRequest): Response<Playlist>

    @DELETE("api/playlists/{id}")
    suspend fun deletePlaylist(@Path("id") playlistId: Int): Response<Unit>

    // --- Musik-Bibliotheken (kind=music) ---

    @GET("api/libraries/{id}/albums")
    suspend fun getAlbums(
        @Path("id") libraryId: Int,
        @Query("genre") genre: List<String>? = null
    ): Response<List<MusicAlbum>>

    @GET("api/albums/{id}")
    suspend fun getAlbumDetail(@Path("id") albumId: Int): Response<AlbumDetail>

    @PUT("api/albums/{id}/favorite")
    suspend fun setAlbumFavorite(
        @Path("id") albumId: Int,
        @Body request: SetAlbumFavoriteRequest
    ): Response<Unit>

    @PUT("api/albums/{id}/metadata")
    suspend fun updateAlbumMetadata(
        @Path("id") albumId: Int,
        @Body request: UpdateMusicAlbumMetadataRequest
    ): Response<Unit>

    @PUT("api/items/{id}/music-metadata")
    suspend fun updateMusicItemMetadata(
        @Path("id") itemId: Int,
        @Body request: UpdateMusicItemMetadataRequest
    ): Response<Unit>

    @GET("api/libraries/{id}/genres")
    suspend fun getGenres(@Path("id") libraryId: Int): Response<List<String>>

    // Activity-Log-Parity fuer den Musik-Player (bisher von KEINEM Client
    // dieser App aufgerufen, siehe Server-CLAUDE.md "Gerät + Wiedergabe-Ende/
    // -Fehler" — additiv, nur vom neuen MusicPlaybackService genutzt).
    @POST("api/playback/{id}/start")
    suspend fun playbackStart(@Path("id") id: Int): Response<Unit>

    @POST("api/playback/{id}/stop")
    suspend fun playbackStop(@Path("id") id: Int, @Body request: PlaybackStopRequest): Response<Unit>

    // "Nächste Folge automatisch starten" — die Reihenfolge (Staffelwechsel,
    // Doppelfolgen, Auflösungsvarianten) entscheidet der SERVER
    // (store.NextEpisodeCandidates, siehe Server-Repo api/playback_next.go).
    // Antwort: {"next": <Item>} oder {"next": null} — letzteres ist der
    // Normalfall "letzte Folge der Serie", kein Fehler (kein 404).
    @GET("api/items/{id}/next-episode")
    suspend fun getNextEpisode(@Path("id") id: Int): Response<NextEpisodeResponse>

    // Pro-Konto-Wiedergabe-Einstellungen (serverseitig in user_settings, damit
    // die Einstellung auch auf dem nächsten Gerät gilt). Default: AUS.
    @GET("api/playback/preferences")
    suspend fun getPlaybackPreferences(): Response<PlaybackPreferences>

    @PUT("api/playback/preferences")
    suspend fun setPlaybackPreferences(@Body request: PlaybackPreferences): Response<Unit>

    // Gesehen-Sync zwischen zwei Konten (Server-Repo: api/watch_links.go).
    // Die eigentliche Synchronisierung läuft komplett auf dem Server — die
    // App verwaltet nur Anfragen/Bestätigungen. Normale Session, kein Admin.
    @GET("api/users/names")
    suspend fun getOtherUserNames(): Response<List<OtherUser>>

    @GET("api/watch-links")
    suspend fun getWatchLinks(): Response<List<WatchLink>>

    @POST("api/watch-links")
    suspend fun requestWatchLink(@Body request: WatchLinkRequest): Response<Unit>

    @POST("api/watch-links/{partnerId}/confirm")
    suspend fun confirmWatchLink(@Path("partnerId") partnerId: Int): Response<Unit>

    @DELETE("api/watch-links/{partnerId}")
    suspend fun deleteWatchLink(@Path("partnerId") partnerId: Int): Response<Unit>
}
