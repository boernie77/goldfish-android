package com.goldfish.android.data.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class LoginRequest(
    val username: String,
    val password: String
)

@JsonClass(generateAdapter = true)
data class AuthStatus(
    @Json(name = "loggedIn") val isAuthenticated: Boolean = false,
    val username: String? = null,
    @Json(name = "isAdmin") val isAdmin: Boolean = false
)

@JsonClass(generateAdapter = true)
data class Library(
    val id: Int,
    val name: String,
    val kind: String, // "movies", "tv", "private", "music"
    val sortOrder: Int = 0,
    val channelLabelOnTop: Boolean = true,
    // Server 1.6.12+: Bibliothek liest zusaetzlich Bilder ein ("🖼 Bilder").
    val imagesEnabled: Boolean = false
)

@JsonClass(generateAdapter = true)
data class LibraryStats(
    val totalItems: Int = 0,
    val folderCount: Int = 0
)

@JsonClass(generateAdapter = true)
data class Metadata(
    val id: Int = 0,
    val title: String? = null,
    val year: Int? = null,
    val overview: String? = null,
    val rating: Double? = null,
    val genres: String? = null,
    val posterPath: String? = null,
    val tmdbType: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    @Json(name = "runtimeMin") val runtime: Int? = null,
    val backdropPath: String? = null,
    val imdbId: String? = null,
    val tmdbId: Int? = null,
    // Episode → Show (metadata.parent_id im Server). Grundlage fuer die
    // Serien-Sammelkachel im Person-Filter (User-Wunsch 2026-09-20: Episoden-
    // Treffer nach Serie buendeln statt einzeln zu zeigen) und fuer den
    // klickbaren Serienlink in der Episoden-Detailansicht.
    val parentId: Int? = null,
    // Bei Episoden der posterPath der Serie (Server ab 1.4.48, im JSON
    // omitempty — aeltere Server liefern ihn nie, daher nullable). Die
    // Startseiten-Streifen „Als naechstes" und „Zuletzt hinzugefuegt" zeigen
    // damit wie der Browser das Serienposter statt des Folgenbilds.
    val showPosterPath: String? = null,
    // Erstausstrahlung (TMDB, ISO-Zeitstempel "YYYY-MM-DDT00:00:00Z"; der
    // Server liefert bei fehlendem Datum den Go-Nullwert "0001-…"). Grundlage
    // fuer das chronologische Einreihen der Fehlt-Kacheln im Tatort-Katalog.
    val releaseDate: String? = null
)

@JsonClass(generateAdapter = true)
data class Item(
    val id: Int,
    val title: String,
    val libraryId: Int,
    val metadataId: Int? = null,
    val watched: Boolean = false,
    val favorite: Boolean = false,
    val durationSec: Double = 0.0,
    val width: Int = 0,
    val height: Int = 0,
    val sizeBytes: Long = 0,
    val hasThumb: Boolean = false,
    val metadata: Metadata? = null,
    val resumePosSec: Double? = null,
    val relPath: String? = null,
    val addedAt: String? = null,
    val releasedAt: String? = null,    // creation_time aus ffprobe, Fallback ModTime
    val metadataConfirmed: Boolean = false,
    val bitrateKbps: Int = 0,
    // variantCount kommt direkt vom Server (attachVariantCounts in sqlite.go).
    // Library-uebergreifender Geschwister-Counter — auch wenn die Geschwister
    // in einer anderen Library liegen und im Grid gar nicht auftauchen.
    val variantCount: Int = 0,
    val container: String? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    // Musik-Felder (nur kind=music, aus eingebetteten Dateitags gelesen — siehe
    // Server-CLAUDE.md "Musik-Bibliotheken"). Cover kommt separat ueber
    // musicAlbumId + /api/poster/album/{id}, kein eigenes Item-Feld dafuer.
    val artist: String? = null,
    val album: String? = null,
    val genre: String? = null,
    val trackNo: Int? = null,
    val musicAlbumId: Int? = null,
    // Erscheinungsjahr aus dem Musik-Tag — bewusst eigenes Feld, NICHT releasedAt
    // (das ist bei jedem Item durch den Datei-mtime-Fallback immer gesetzt).
    val year: Int? = null,
    // user_item_state.last_played_at — fuer den "zuletzt abgespielt zuerst"-Filter
    // in der "Alle Titel"-Ansicht.
    val lastPlayedAt: String? = null,
    // Nur in der Startseiten-Antwort („Als naechstes", Server ab 1.4.49):
    // wann der User zuletzt in DIESER Serie geschaut hat — Sortierschluessel
    // des globalen Streifens wie im Browser views.js.
    val showLastActivity: String? = null,
    // Bewusst aus der Varianten-Gruppierung genommen (Server: "Als eigene
    // Kacheln trennen") — dann nie mit gleicher metadataId zusammenfassen.
    val variantSplit: Boolean = false,
    // Nur clientseitig: Anzahl der Dateien, die groupVariants() in dieser
    // Kachel gebuendelt hat (wie _variants.length im Browser). Nicht Teil der
    // Server-JSON.
    @Transient val groupedCount: Int = 0
) {
    val displayTitle: String
        get() = metadata?.title?.takeIf { it.isNotBlank() } ?: title

    val isMovie: Boolean
        get() = metadata?.tmdbType == "movie"

    val isTvEpisode: Boolean
        get() = metadata?.tmdbType == "episode"
}

@JsonClass(generateAdapter = true)
data class HomeSection(
    val library: Library,
    @Json(name = "continue") val continueItems: List<Item> = emptyList(),
    val nextUp: List<Item> = emptyList(),
    val recent: List<Item> = emptyList()
)

@JsonClass(generateAdapter = true)
data class HomeResponse(
    val sections: List<HomeSection> = emptyList()
)

@JsonClass(generateAdapter = true)
data class PlaybackInfo(
    val mode: String = "",
    val url: String = "",
    val item: Item? = null,
    val profiles: List<PlaybackProfile>? = null,
    val streams: List<MediaStream>? = null,
    val profile: String? = null,
    val interlaced: Boolean = false,
    val deinterlace: String? = null
)

@JsonClass(generateAdapter = true)
data class PlaybackProfile(
    @Json(name = "ID") val id: String,
    @Json(name = "Label") val label: String,
    @Json(name = "MaxHeight") val maxHeight: Int = 0,
    @Json(name = "VideoKbps") val videoKbps: Int = 0,
    @Json(name = "AudioKbps") val audioKbps: Int = 0
)

@JsonClass(generateAdapter = true)
data class MediaStream(
    val index: Int,
    val type: String,
    val language: String? = null,
    val codec: String? = null,
    val title: String? = null,
    val isDefault: Boolean = false,
    val isForced: Boolean = false
)

@JsonClass(generateAdapter = true)
data class WatchedRequest(
    val watched: Boolean
)

@JsonClass(generateAdapter = true)
data class FavoriteRequest(
    val favorite: Boolean
)

@JsonClass(generateAdapter = true)
data class ResumeRequest(
    val positionSec: Double
)

@JsonClass(generateAdapter = true)
data class ResumeResponse(
    val positionSec: Double = 0.0
)

@JsonClass(generateAdapter = true)
data class ItemsResponse(
    val items: List<Item> = emptyList(),
    val total: Int = 0
)

@JsonClass(generateAdapter = true)
data class FolderItem(
    @Json(name = "name") val folder: String,
    @Json(name = "itemCount") val count: Int = 0,
    @Json(name = "thumbItemId") val thumbItemId: Int? = null,
    val metadataId: Int? = null,
    val metadata: Metadata? = null,
    val drilldown: Boolean = false,
    // Bilder-Bibliotheken (Server 1.6.12+, nur mit ?images=1): Bilder in/unter
    // diesem Ordner + Vorschaubild. Reine Bild-Ordner haben itemCount 0.
    val imageCount: Int = 0,
    val thumbImageId: Int? = null,
    val addedAt: String? = null
)

/** Bild einer Bilder-Bibliothek (`GET /api/libraries/{id}/images?folder=`). */
@JsonClass(generateAdapter = true)
data class ImageItem(
    val id: Int,
    val libraryId: Int = 0,
    val relPath: String = "",
    val title: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val sizeBytes: Long = 0,
    val addedAt: String? = null
)

@JsonClass(generateAdapter = true)
data class FolderDrilldownRequest(
    val folder: String,
    val drilldown: Boolean
)

// --- Season / Episode Models ---

// ShowInfo: wie Metadata, aber genres kommt als echtes JSON-Array (nicht als String)
@JsonClass(generateAdapter = true)
data class ShowInfo(
    val id: Int = 0,
    val title: String? = null,
    val year: Int? = null,
    val overview: String? = null,
    val rating: Double? = null,
    val genres: List<String> = emptyList(),  // Array in seasons-API
    val posterPath: String? = null,
    val backdropPath: String? = null,
    val tmdbType: String? = null,
    val tmdbId: Int? = null,
    @Json(name = "runtimeMin") val runtime: Int? = null,
    val firstAirDate: String? = null,
    val lastAirDate: String? = null,
    val status: String? = null,
    val numberOfSeasons: Int? = null,
    val numberOfEpisodes: Int? = null
)

@JsonClass(generateAdapter = true)
data class SeasonResponse(
    val seasons: List<SeasonInfo> = emptyList(),
    val show: ShowInfo? = null,
    val showTmdbId: Int? = null
)

@JsonClass(generateAdapter = true)
data class SeasonInfo(
    val seasonNumber: Int,
    val name: String = "",
    val posterPath: String? = null,
    val airDate: String? = null,
    val ownedCount: Int = 0,
    val total: Int = 0,
    val episodes: List<EpisodeInfo> = emptyList()
)

@JsonClass(generateAdapter = true)
data class EpisodeInfo(
    val season: Int,
    val episode: Int,
    val title: String? = null,
    val overview: String? = null,
    val airDate: String? = null,
    val stillPath: String? = null,
    val owned: Boolean = false,
    val itemId: Int? = null
)

// --- Collections ---

@JsonClass(generateAdapter = true)
data class MediaCollection(
    val id: Int,
    val name: String,
    val movieCount: Int = 0,
    val posterPath: String? = null,
    val partCount: Int = 0,
    val hiddenCount: Int = 0,
    // Ordner-Sammlung (Server ab 1.4.57): kind="folder", negative id. Die
    // Kachel oeffnet den Ordner `folder` der Bibliothek `libraryId` in der
    // Ordner-Ansicht (nie Staffel-Ansicht); movieCount = Anzahl Dateien.
    // drilldown = "Unterordner einzeln anzeigen" des Ordners (Tatort:
    // Kommissar-Ordner als Kacheln statt aller Folgen flach).
    val kind: String? = null,
    val libraryId: Int? = null,
    val folder: String? = null,
    val drilldown: Boolean = false
) {
    val isFolderCollection: Boolean get() = kind == "folder" && libraryId != null && !folder.isNullOrBlank()
}

// --- Ermittler-Katalog (Tatort, Server ab 1.4.65) ---
// GET /api/libraries/{id}/catalog?folder=…[&team=…]. Ohne Unterordner im
// folder (Sammlungs-Wurzel) kommen `groups`, sonst teams/total/owned/missing.
// available=false → Serie hat keinen Katalog, nichts anzeigen.

@JsonClass(generateAdapter = true)
data class CatalogEntry(
    val nr: String = "",
    val title: String = "",
    val date: String = "",          // YYYY-MM-DD
    val sender: String? = null,
    val ermittler: List<String> = emptyList()
)

@JsonClass(generateAdapter = true)
data class CatalogGroup(
    val team: String = "",
    val folder: String = "",        // leer = Team hat keinen eigenen Ordner
    val total: Int = 0,
    val owned: Int = 0
)

@JsonClass(generateAdapter = true)
data class CatalogResponse(
    val available: Boolean = false,
    val teams: List<String> = emptyList(),
    val total: Int = 0,
    val owned: Int = 0,
    val missing: List<CatalogEntry> = emptyList(),
    val groups: List<CatalogGroup> = emptyList()
)

@JsonClass(generateAdapter = true)
data class MediaCollectionPart(
    val tmdbId: Int? = null,
    val title: String? = null,
    val owned: Boolean = false,
    val itemId: Int? = null,
    val posterPath: String? = null,
    val year: Int? = null,
    val overview: String? = null,
    val hidden: Boolean = false
)

// --- Playlists ---

@JsonClass(generateAdapter = true)
data class Playlist(
    val id: Int,
    val name: String,
    val itemCount: Int = 0,
    val posterItemId: Int? = null,
    val posterMetadataId: Int? = null,
    val createdAt: String? = null,
    val kind: String = "video" // "video" | "music"
)

@JsonClass(generateAdapter = true)
data class CreatePlaylistRequest(
    val name: String,
    val kind: String = "video"
)

@JsonClass(generateAdapter = true)
data class AddPlaylistItemRequest(
    val itemId: Int
)

@JsonClass(generateAdapter = true)
data class AddPlaylistItemResponse(
    val added: Boolean = false
)

// --- Musik-Bibliotheken (kind=music) ---

@JsonClass(generateAdapter = true)
data class MusicAlbum(
    val id: Int,
    val libraryId: Int,
    val artist: String = "",
    val album: String = "",
    val year: Int? = null,
    val genre: String? = null,
    val coverSource: String? = null,
    val trackCount: Int? = null,
    val favorite: Boolean? = null
) {
    val displayTitle: String
        get() = album.ifBlank { "(Unbekanntes Album)" }
}

@JsonClass(generateAdapter = true)
data class AlbumDetail(
    val album: MusicAlbum,
    val tracks: List<Item> = emptyList()
)

@JsonClass(generateAdapter = true)
data class SetAlbumFavoriteRequest(
    val favorite: Boolean
)

@JsonClass(generateAdapter = true)
data class UpdateMusicAlbumMetadataRequest(
    val artist: String? = null,
    val album: String? = null,
    val genre: String? = null,
    val year: Int? = null
)

@JsonClass(generateAdapter = true)
data class PlaybackStopRequest(
    val reason: String, // "ended" | "closed"
    val positionSec: Double = 0.0,
    val durationSec: Double = 0.0
)

@JsonClass(generateAdapter = true)
data class UpdateMusicItemMetadataRequest(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val trackNo: Int? = null,
    val genre: String? = null
)

// --- "Nächste Folge automatisch starten" (Server-Repo: api/playback_next.go) ---

/** Antwort von GET api/items/{id}/next-episode.
 *  `next == null` heißt "letzte Folge der Serie" (oder das Item gehört zu
 *  keiner Serie) — bewusst kein Fehler: der Server antwortet mit 200 und
 *  {"next": null}, damit jeder Client diesen Normalfall ohne
 *  Fehlerbehandlung abbilden kann. */
@JsonClass(generateAdapter = true)
data class NextEpisodeResponse(
    val next: Item? = null
)

/** Pro-Konto-Wiedergabe-Einstellungen (GET/PUT api/playback/preferences).
 *  Liegen serverseitig in user_settings — nur so gilt der Schalter auch auf
 *  dem nächsten Gerät. Default AUS (bisheriges Verhalten). Das Auflösungs-
 *  Profil ist bewusst NICHT Teil der Server-Präferenzen: es wird clientseitig
 *  gemerkt und beim Folgenstart als `?profile=` mitgeschickt. */
@JsonClass(generateAdapter = true)
data class PlaybackPreferences(
    val autoplayNext: Boolean = false
)

// --- Gesehen-Sync zwischen zwei Konten (Server-Repo: api/watch_links.go) ---

/** Eintrag aus GET api/users/names — alle anderen Konten außer dem eigenen. */
@JsonClass(generateAdapter = true)
data class OtherUser(
    val id: Int = 0,
    val username: String = ""
)

/** Eintrag aus GET api/watch-links. `status` ist "accepted",
 *  "pending_incoming" (Partner hat angefragt, wir müssen bestätigen) oder
 *  "pending_outgoing" (wir haben angefragt, Partner muss bestätigen). */
@JsonClass(generateAdapter = true)
data class WatchLink(
    val partnerId: Int = 0,
    val partnerName: String = "",
    val status: String = ""
)

/** Body für POST api/watch-links. Eine Gegenanfrage bestätigt der Server
 *  automatisch. */
@JsonClass(generateAdapter = true)
data class WatchLinkRequest(
    val username: String
)

// --- Cast / Schauspieler ---

@JsonClass(generateAdapter = true)
data class CastMember(
    val personId: Int = 0,
    val tmdbId: Int = 0,
    val name: String = "",
    val profilePath: String? = null,
    val character: String = "",
    val role: String = "",     // "main" | "guest"
    val order: Int = 0
)

/** Ergebnis von GET /api/search/people (aufgegliederte Trefferanzeige,
 *  User-Wunsch 2026-09-20 — Server v1.4.22). Eigenstaendiges Modell statt
 *  [CastMember]-Wiederverwendung, da die Felder abweichen (id/tmdbId/name/
 *  profilePath ohne character/role/order — Server liefert eine reine
 *  Personen-Liste, keine Rollen). Browser-Pendant: cards.js
 *  renderSearchPersonCard / internal/model/types.go Person. */
@JsonClass(generateAdapter = true)
data class PersonSearchResult(
    val id: Long = 0,
    val tmdbId: Long = 0,
    val name: String = "",
    val profilePath: String = ""
)

/** TMDB-Suchergebnis vom Goldfish-Server (/api/metadata/search).
 *  Wird fuer lokale Bibliotheken-Anreicherung verwendet. */
@JsonClass(generateAdapter = true)
data class TmdbSearchResult(
    val tmdbType: String = "",  // "movie" | "tv"
    val id: Long = 0,
    val title: String = "",
    val originalTitle: String = "",
    val year: Int = 0,
    val overview: String = "",
    val rating: Double = 0.0,
    val posterPath: String? = null,
    val backdropPath: String? = null
)
