package com.example.data.repository

import android.content.Context
import android.net.Uri
import com.example.data.local.CategoryEntity
import com.example.data.local.ContentType
import com.example.data.local.EpgProgramEntity
import com.example.data.local.KurdStbDao
import com.example.data.local.PortalEntity
import com.example.data.local.PortalType
import com.example.data.local.StreamItemEntity
import com.example.data.local.WatchHistoryEntity
import com.example.data.remote.M3uParser
import com.example.data.remote.StalkerPortalClient
import com.example.data.remote.VodDetailInfo
import com.example.data.remote.XmltvParser
import com.example.data.remote.XtreamApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream

data class SyncSummary(
    val portal: PortalEntity,
    val liveCount: Int,
    val movieCount: Int,
    val seriesCount: Int,
)

class IptvRepository(
    private val context: Context,
    private val dao: KurdStbDao,
    private val okHttpClient: OkHttpClient,
    private val xtreamClient: XtreamApiClient,
    private val stalkerClient: StalkerPortalClient,
) {

    val portals: Flow<List<PortalEntity>> = dao.observePortals()

    fun observeCategories(portalId: Long, type: ContentType): Flow<List<CategoryEntity>> =
        dao.observeCategories(portalId, type)

    fun observeStreams(portalId: Long, type: ContentType): Flow<List<StreamItemEntity>> =
        dao.observeStreams(portalId, type)

    fun observeFavorites(portalId: Long): Flow<List<StreamItemEntity>> =
        dao.observeFavorites(portalId)

    fun observeWatchHistory(portalId: Long): Flow<List<WatchHistoryEntity>> =
        dao.observeWatchHistory(portalId)

    fun observeEpgInRange(portalId: Long, fromMs: Long, toMs: Long): Flow<List<EpgProgramEntity>> =
        dao.observeEpgInRange(portalId, fromMs, toMs)

    suspend fun getPortalById(id: Long): PortalEntity? = dao.getPortalById(id)

    suspend fun savePortalAndSync(portal: PortalEntity, userAgent: String): SyncSummary =
        withContext(Dispatchers.IO) {
            val savedId = if (portal.id == 0L) {
                dao.insertPortal(portal)
            } else {
                dao.updatePortal(portal)
                portal.id
            }
            val current = portal.copy(id = savedId)
            syncPortal(current, userAgent)
        }

    suspend fun syncPortal(portal: PortalEntity, userAgent: String): SyncSummary =
        withContext(Dispatchers.IO) {
            val favLive = dao.getFavoriteRemoteIds(portal.id, ContentType.LIVE).toSet()
            val favMovies = dao.getFavoriteRemoteIds(portal.id, ContentType.MOVIE).toSet()
            val favSeries = dao.getFavoriteRemoteIds(portal.id, ContentType.SERIES).toSet()

            var updatedPortal = portal
            val categories: List<CategoryEntity>
            val streams: List<StreamItemEntity>
            var epgToLoad: String? = portal.epgUrl.takeIf { it.isNotBlank() }

            when (portal.type) {
                PortalType.XTREAM -> {
                    val res = xtreamClient.syncCatalog(
                        portal = portal,
                        userAgent = userAgent,
                        favoriteLiveIds = favLive,
                        favoriteMovieIds = favMovies,
                        favoriteSeriesIds = favSeries,
                    )
                    categories = res.categories
                    streams = res.streams
                    updatedPortal = portal.copy(
                        status = res.accountInfo.status,
                        expiryDate = res.accountInfo.expiryDate,
                        maxConnections = res.accountInfo.maxConnections,
                        activeConnections = res.accountInfo.activeConnections,
                    )
                    if (epgToLoad.isNullOrBlank()) {
                        val base = portal.serverUrl.trim().trimEnd('/')
                        epgToLoad = "$base/xmltv.php?username=${portal.username}&password=${portal.password}"
                    }
                }

                PortalType.STALKER -> {
                    val res = stalkerClient.syncCatalog(
                        portal = portal,
                        userAgent = userAgent,
                        favoriteLiveIds = favLive,
                        favoriteMovieIds = favMovies,
                        favoriteSeriesIds = favSeries,
                    )
                    categories = res.categories
                    streams = res.streams
                    updatedPortal = portal.copy(
                        status = res.status,
                        expiryDate = res.expiryDate,
                    )
                }

                PortalType.M3U_URL -> {
                    val req = Request.Builder()
                        .url(portal.serverUrl.trim())
                        .header("User-Agent", userAgent)
                        .build()
                    val parsed = okHttpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            throw IllegalStateException("HTTP ${resp.code}")
                        }
                        val bytes = resp.body?.bytes() ?: ByteArray(0)
                        M3uParser.parse(
                            portalId = portal.id,
                            inputStream = ByteArrayInputStream(bytes),
                            favoriteLiveIds = favLive,
                            favoriteMovieIds = favMovies,
                            favoriteSeriesIds = favSeries,
                        )
                    }
                    categories = parsed.categories
                    streams = parsed.streams
                    if (epgToLoad.isNullOrBlank()) epgToLoad = parsed.epgUrl
                    updatedPortal = portal.copy(
                        status = "Active",
                        epgUrl = epgToLoad.orEmpty(),
                    )
                }

                PortalType.M3U_FILE -> {
                    val uri = Uri.parse(portal.localFileUri)
                    val input = context.contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException("Cannot open selected M3U file")
                    val parsed = input.use {
                        M3uParser.parse(
                            portalId = portal.id,
                            inputStream = it,
                            favoriteLiveIds = favLive,
                            favoriteMovieIds = favMovies,
                            favoriteSeriesIds = favSeries,
                        )
                    }
                    categories = parsed.categories
                    streams = parsed.streams
                    if (epgToLoad.isNullOrBlank()) epgToLoad = parsed.epgUrl
                    updatedPortal = portal.copy(
                        status = "Active",
                        epgUrl = epgToLoad.orEmpty(),
                    )
                }
            }

            dao.replacePortalCatalog(portal.id, categories, streams)

            val liveCount = streams.count { it.contentType == ContentType.LIVE }
            val movieCount = streams.count { it.contentType == ContentType.MOVIE }
            val seriesCount = streams.count { it.contentType == ContentType.SERIES }

            val finalized = updatedPortal.copy(
                lastSyncedAt = System.currentTimeMillis(),
                liveCount = liveCount,
                movieCount = movieCount,
                seriesCount = seriesCount,
            )
            dao.updatePortal(finalized)

            // Best-effort XMLTV refresh if available
            if (!epgToLoad.isNullOrBlank()) {
                runCatching { refreshXmltvEpg(finalized.id, epgToLoad, userAgent) }
            }

            SyncSummary(
                portal = finalized,
                liveCount = liveCount,
                movieCount = movieCount,
                seriesCount = seriesCount,
            )
        }

    suspend fun refreshXmltvEpg(portalId: Long, epgUrl: String, userAgent: String): Int =
        withContext(Dispatchers.IO) {
            if (epgUrl.isBlank()) return@withContext 0
            val req = Request.Builder()
                .url(epgUrl.trim())
                .header("User-Agent", userAgent)
                .build()
            val programs = okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("EPG HTTP ${resp.code}")
                val body = resp.body ?: return@use emptyList()
                body.byteStream().use { XmltvParser.parse(portalId, it) }
            }
            if (programs.isNotEmpty()) {
                dao.replacePortalEpg(portalId, programs)
            }
            programs.size
        }

    suspend fun fetchShortEpgForChannel(
        portal: PortalEntity,
        channel: StreamItemEntity,
        userAgent: String,
    ): List<EpgProgramEntity> = withContext(Dispatchers.IO) {
        val fetched = when (portal.type) {
            PortalType.XTREAM -> xtreamClient.fetchShortEpg(
                portal = portal,
                streamId = channel.remoteId,
                epgChannelId = channel.epgChannelId,
                userAgent = userAgent,
            )
            PortalType.STALKER -> stalkerClient.fetchShortEpg(
                portal = portal,
                channelId = channel.remoteId,
                epgChannelId = channel.epgChannelId,
                userAgent = userAgent,
            )
            else -> emptyList()
        }
        if (fetched.isNotEmpty()) {
            dao.deleteEpgForChannel(portal.id, channel.epgChannelId)
            dao.insertEpgPrograms(fetched)
        }
        fetched
    }

    suspend fun resolvePlayableUrl(
        portal: PortalEntity?,
        item: StreamItemEntity,
        userAgent: String,
    ): String = withContext(Dispatchers.IO) {
        if (portal != null && portal.type == PortalType.STALKER && item.cmd.isNotBlank()) {
            return@withContext stalkerClient.createLink(
                portal = portal,
                cmd = item.cmd,
                contentType = item.contentType,
                userAgent = userAgent,
            )
        }
        item.streamUrl
    }

    fun buildPlaybackHeaders(portal: PortalEntity?, userAgent: String): Map<String, String> {
        return if (portal != null && portal.type == PortalType.STALKER) {
            stalkerClient.buildStreamHeaders(portal, userAgent)
        } else {
            mapOf(
                "User-Agent" to userAgent.ifBlank { "IPTVSmartersPro" },
                "Accept" to "*/*",
                "Connection" to "keep-alive",
            )
        }
    }

    fun buildCatchupUrl(
        portal: PortalEntity,
        channel: StreamItemEntity,
        program: EpgProgramEntity,
    ): String? {
        if (portal.type != PortalType.XTREAM) return null
        val durMinutes = ((program.endTimeMs - program.startTimeMs) / 60_000L).toInt().coerceAtLeast(1)
        return xtreamClient.buildCatchupUrl(
            portal = portal,
            streamId = channel.remoteId,
            startTimeMs = program.startTimeMs,
            durationMinutes = durMinutes,
        )
    }

    suspend fun fetchVodDetails(
        portal: PortalEntity,
        item: StreamItemEntity,
        userAgent: String,
    ): VodDetailInfo? = withContext(Dispatchers.IO) {
        if (portal.type != PortalType.XTREAM) return@withContext null
        val detail = if (item.contentType == ContentType.SERIES) {
            xtreamClient.fetchSeriesInfo(portal, item.remoteId, userAgent)
        } else {
            xtreamClient.fetchMovieInfo(portal, item.remoteId, userAgent)
        }
        dao.updateVodMetadata(
            itemId = item.id,
            plot = detail.plot.ifBlank { item.plot },
            genre = detail.genre.ifBlank { item.genre },
            cast = detail.cast.ifBlank { item.cast },
            director = detail.director.ifBlank { item.director },
            duration = detail.duration.ifBlank { item.duration },
            year = detail.year.ifBlank { item.year },
            rating = if (detail.rating > 0f) detail.rating else item.rating,
        )
        detail
    }

    suspend fun toggleFavorite(item: StreamItemEntity) {
        dao.setFavorite(item.id, !item.isFavorite)
    }

    suspend fun setCategoryLocked(categoryId: Long, locked: Boolean) {
        dao.setCategoryLocked(categoryId, locked)
    }

    suspend fun deletePortal(portal: PortalEntity) {
        dao.deletePortal(portal)
    }

    suspend fun saveWatchProgress(
        portalId: Long,
        streamKey: String,
        streamItemId: Long,
        contentType: ContentType,
        title: String,
        subtitle: String,
        logoUrl: String,
        streamUrl: String,
        cmd: String,
        positionMs: Long,
        durationMs: Long,
    ) {
        if (portalId <= 0L) return
        dao.upsertWatchHistory(
            WatchHistoryEntity(
                portalId = portalId,
                streamKey = streamKey,
                streamItemId = streamItemId,
                contentType = contentType,
                title = title,
                subtitle = subtitle,
                logoUrl = logoUrl,
                streamUrl = streamUrl,
                cmd = cmd,
                positionMs = positionMs.coerceAtLeast(0L),
                durationMs = durationMs.coerceAtLeast(0L),
                lastWatchedAt = System.currentTimeMillis(),
            )
        )
    }

    suspend fun clearHistory(portalId: Long) {
        dao.clearHistoryForPortal(portalId)
    }
}
