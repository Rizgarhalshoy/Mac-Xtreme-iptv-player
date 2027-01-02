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
import com.example.data.remote.PortalUrlHelper
import com.example.data.remote.StalkerPortalClient
import com.example.data.remote.VodDetailInfo
import com.example.data.remote.XmltvParser
import com.example.data.remote.XtreamApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.IOException
import java.net.ConnectException
import java.net.URLEncoder
import java.net.UnknownHostException
import javax.net.ssl.SSLException

data class SyncSummary(
    val portal: PortalEntity,
    val liveCount: Int,
    val movieCount: Int,
    val seriesCount: Int,
    val categoriesCount: Int = 0,
    val epgUrlToLoad: String? = null,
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

    suspend fun savePortalOnly(portal: PortalEntity): Long =
        withContext(Dispatchers.IO) {
            val normalizedPortal = portal.copy(
                serverUrl = if (portal.type != PortalType.M3U_FILE) {
                    PortalUrlHelper.normalizeServerUrl(portal.serverUrl)
                } else portal.serverUrl,
                macAddress = PortalUrlHelper.normalizeMacAddress(portal.macAddress),
            )
            if (normalizedPortal.id == 0L) {
                dao.insertPortal(normalizedPortal)
            } else {
                dao.updatePortal(normalizedPortal)
                normalizedPortal.id
            }
        }

    suspend fun saveBulkPortals(items: List<PortalEntity>): Int =
        withContext(Dispatchers.IO) {
            if (items.isEmpty()) return@withContext 0
            val existing = dao.observePortals().first()
            val seenKeys = existing.map { p ->
                "${p.type.name}|${PortalUrlHelper.normalizeServerUrl(p.serverUrl).lowercase()}|${p.macAddress.uppercase()}|${p.username.lowercase()}"
            }.toMutableSet()
            var added = 0
            for (raw in items) {
                val normalized = raw.copy(
                    serverUrl = if (raw.type != PortalType.M3U_FILE) {
                        PortalUrlHelper.normalizeServerUrl(raw.serverUrl)
                    } else raw.serverUrl,
                    macAddress = PortalUrlHelper.normalizeMacAddress(raw.macAddress),
                )
                val key = "${normalized.type.name}|${normalized.serverUrl.lowercase()}|${normalized.macAddress.uppercase()}|${normalized.username.lowercase()}"
                if (seenKeys.add(key)) {
                    dao.insertPortal(normalized)
                    added++
                }
            }
            added
        }

    suspend fun savePortalAndSync(
        portal: PortalEntity,
        userAgent: String,
        onPortalSaved: (Long) -> Unit = {},
        onProgress: (stage: String, categoriesCount: Int, liveCount: Int, movieCount: Int, seriesCount: Int) -> Unit = { _, _, _, _, _ -> },
    ): SyncSummary = withContext(Dispatchers.IO) {
        val normalizedPortal = portal.copy(
            serverUrl = if (portal.type != PortalType.M3U_FILE) {
                PortalUrlHelper.normalizeServerUrl(portal.serverUrl)
            } else portal.serverUrl,
            macAddress = PortalUrlHelper.normalizeMacAddress(portal.macAddress),
        )
        val savedId = if (normalizedPortal.id == 0L) {
            dao.insertPortal(normalizedPortal)
        } else {
            dao.updatePortal(normalizedPortal)
            normalizedPortal.id
        }
        val current = normalizedPortal.copy(id = savedId)
        onPortalSaved(savedId)
        syncPortal(current, userAgent, onProgress = onProgress)
    }

    suspend fun syncPortal(
        portal: PortalEntity,
        userAgent: String,
        onProgress: (stage: String, categoriesCount: Int, liveCount: Int, movieCount: Int, seriesCount: Int) -> Unit = { _, _, _, _, _ -> },
    ): SyncSummary = withContext(Dispatchers.IO) {
        val favLive = dao.getFavoriteRemoteIds(portal.id, ContentType.LIVE).toSet()
        val favMovies = dao.getFavoriteRemoteIds(portal.id, ContentType.MOVIE).toSet()
        val favSeries = dao.getFavoriteRemoteIds(portal.id, ContentType.SERIES).toSet()

        val lockedLive = dao.getLockedCategoryRemoteIds(portal.id, ContentType.LIVE).toSet()
        val lockedMovies = dao.getLockedCategoryRemoteIds(portal.id, ContentType.MOVIE).toSet()
        val lockedSeries = dao.getLockedCategoryRemoteIds(portal.id, ContentType.SERIES).toSet()

        fun applyLocks(cats: List<CategoryEntity>): List<CategoryEntity> = cats.map { cat ->
            val locked = when (cat.contentType) {
                ContentType.LIVE -> cat.remoteId in lockedLive
                ContentType.MOVIE -> cat.remoteId in lockedMovies
                ContentType.SERIES -> cat.remoteId in lockedSeries
            }
            if (locked) cat.copy(isLocked = true) else cat
        }

        val stateMutex = Mutex()
        var updatedPortal = portal.copy(
            serverUrl = if (portal.type != PortalType.M3U_FILE) {
                PortalUrlHelper.normalizeServerUrl(portal.serverUrl)
            } else portal.serverUrl,
            macAddress = PortalUrlHelper.normalizeMacAddress(portal.macAddress),
        )
        var categoriesCount = 0
        var liveCount = 0
        var movieCount = 0
        var seriesCount = 0
        var epgToLoad: String? = updatedPortal.epgUrl.takeIf { it.isNotBlank() }

        suspend fun commitSection(
            type: ContentType,
            streams: List<StreamItemEntity>,
            extraCats: List<CategoryEntity>,
        ) {
            if (extraCats.isNotEmpty()) {
                dao.insertCategories(applyLocks(extraCats))
            }
            dao.replacePortalStreamsForType(portal.id, type, streams)
            val snapshot = stateMutex.withLock {
                when (type) {
                    ContentType.LIVE -> liveCount = streams.size
                    ContentType.MOVIE -> movieCount = streams.size
                    ContentType.SERIES -> seriesCount = streams.size
                }
                categoriesCount += extraCats.size
                val nextPortal = updatedPortal.copy(
                    liveCount = liveCount,
                    movieCount = movieCount,
                    seriesCount = seriesCount,
                    lastSyncedAt = System.currentTimeMillis(),
                )
                updatedPortal = nextPortal
                dao.updatePortal(nextPortal)
                Triple(categoriesCount, Triple(liveCount, movieCount, seriesCount), type.name)
            }
            onProgress(
                snapshot.third,
                snapshot.first,
                snapshot.second.first,
                snapshot.second.second,
                snapshot.second.third,
            )
        }

        suspend fun beginStreamingSection(type: ContentType) {
            dao.deleteStreamsForPortalAndType(portal.id, type)
            stateMutex.withLock {
                when (type) {
                    ContentType.LIVE -> liveCount = 0
                    ContentType.MOVIE -> movieCount = 0
                    ContentType.SERIES -> seriesCount = 0
                }
            }
        }

        suspend fun appendStreamingBatch(
            type: ContentType,
            batch: List<StreamItemEntity>,
            extraCats: List<CategoryEntity>,
            runningCount: Int,
        ) {
            if (extraCats.isNotEmpty()) {
                dao.insertCategories(applyLocks(extraCats))
            }
            if (batch.isNotEmpty()) {
                dao.insertStreamsChunked(batch)
            }
            val snapshot = stateMutex.withLock {
                when (type) {
                    ContentType.LIVE -> liveCount = runningCount
                    ContentType.MOVIE -> movieCount = runningCount
                    ContentType.SERIES -> seriesCount = runningCount
                }
                categoriesCount += extraCats.size
                Triple(categoriesCount, Triple(liveCount, movieCount, seriesCount), type.name)
            }
            onProgress(
                snapshot.third,
                snapshot.first,
                snapshot.second.first,
                snapshot.second.second,
                snapshot.second.third,
            )
        }

        suspend fun finishStreamingSection(type: ContentType, totalCount: Int) {
            val snapshot = stateMutex.withLock {
                when (type) {
                    ContentType.LIVE -> liveCount = totalCount
                    ContentType.MOVIE -> movieCount = totalCount
                    ContentType.SERIES -> seriesCount = totalCount
                }
                val nextPortal = updatedPortal.copy(
                    liveCount = liveCount,
                    movieCount = movieCount,
                    seriesCount = seriesCount,
                    lastSyncedAt = System.currentTimeMillis(),
                )
                updatedPortal = nextPortal
                dao.updatePortal(nextPortal)
                Triple(categoriesCount, Triple(liveCount, movieCount, seriesCount), type.name)
            }
            onProgress(
                snapshot.third,
                snapshot.first,
                snapshot.second.first,
                snapshot.second.second,
                snapshot.second.third,
            )
        }

        when (updatedPortal.type) {
            PortalType.XTREAM -> {
                val res = xtreamClient.syncCatalog(
                    portal = updatedPortal,
                    userAgent = userAgent,
                    favoriteLiveIds = favLive,
                    favoriteMovieIds = favMovies,
                    favoriteSeriesIds = favSeries,
                    onAccountAndCategoriesReady = { accountInfo, resolvedUrl, initialCats ->
                        val nextUrl = resolvedUrl.ifBlank { updatedPortal.serverUrl }
                        val preserved = applyLocks(initialCats)
                        dao.replacePortalCategories(portal.id, preserved)
                        stateMutex.withLock {
                            categoriesCount = preserved.size
                            updatedPortal = updatedPortal.copy(
                                serverUrl = nextUrl,
                                status = accountInfo.status,
                                expiryDate = accountInfo.expiryDate,
                                maxConnections = accountInfo.maxConnections,
                                activeConnections = accountInfo.activeConnections,
                            )
                            dao.updatePortal(updatedPortal)
                        }
                        onProgress("CATEGORIES", preserved.size, liveCount, movieCount, seriesCount)
                    },
                    onStreamsSectionReady = { type, sectionStreams, extraCats ->
                        commitSection(type, sectionStreams, extraCats)
                    },
                    onSectionBegin = { type ->
                        beginStreamingSection(type)
                    },
                    onSectionBatch = { type, batch, extraCats, runningCount ->
                        appendStreamingBatch(type, batch, extraCats, runningCount)
                    },
                    onSectionFinish = { type, totalCount ->
                        finishStreamingSection(type, totalCount)
                    },
                )
                categoriesCount = res.categories.size
                liveCount = res.liveCount
                movieCount = res.movieCount
                seriesCount = res.seriesCount
                val resolvedUrl = res.resolvedServerUrl.ifBlank { updatedPortal.serverUrl }
                updatedPortal = updatedPortal.copy(
                    serverUrl = resolvedUrl,
                    status = res.accountInfo.status,
                    expiryDate = res.accountInfo.expiryDate,
                    maxConnections = res.accountInfo.maxConnections,
                    activeConnections = res.accountInfo.activeConnections,
                )
                if (epgToLoad.isNullOrBlank()) {
                    val base = updatedPortal.serverUrl.trim().trimEnd('/')
                    val u = URLEncoder.encode(updatedPortal.username, "UTF-8")
                    val p = URLEncoder.encode(updatedPortal.password, "UTF-8")
                    epgToLoad = "$base/xmltv.php?username=$u&password=$p"
                }
            }

            PortalType.STALKER -> {
                val res = stalkerClient.syncCatalog(
                    portal = updatedPortal,
                    userAgent = userAgent,
                    favoriteLiveIds = favLive,
                    favoriteMovieIds = favMovies,
                    favoriteSeriesIds = favSeries,
                    onCategoriesReady = { status, expiryDate, workingEndpoint, initialCats ->
                        val workingOrigin = PortalUrlHelper.extractOrigin(workingEndpoint)
                        val nextUrl = if (!workingOrigin.isNullOrBlank() &&
                            !updatedPortal.serverUrl.startsWith(workingOrigin, ignoreCase = true)
                        ) workingOrigin else updatedPortal.serverUrl
                        val preserved = applyLocks(initialCats)
                        dao.replacePortalCategories(portal.id, preserved)
                        stateMutex.withLock {
                            categoriesCount = preserved.size
                            updatedPortal = updatedPortal.copy(
                                serverUrl = nextUrl,
                                status = status,
                                expiryDate = expiryDate,
                            )
                            dao.updatePortal(updatedPortal)
                        }
                        onProgress("CATEGORIES", preserved.size, liveCount, movieCount, seriesCount)
                    },
                    onStreamsSectionReady = { type, sectionStreams, extraCats ->
                        commitSection(type, sectionStreams, extraCats)
                    },
                    onSectionBegin = { type ->
                        beginStreamingSection(type)
                    },
                    onSectionBatch = { type, batch, extraCats, runningCount ->
                        appendStreamingBatch(type, batch, extraCats, runningCount)
                    },
                    onSectionFinish = { type, totalCount ->
                        finishStreamingSection(type, totalCount)
                    },
                )
                categoriesCount = res.categories.size
                liveCount = res.liveCount
                movieCount = res.movieCount
                seriesCount = res.seriesCount
                val workingOrigin = PortalUrlHelper.extractOrigin(res.workingEndpoint)
                val nextUrl = if (!workingOrigin.isNullOrBlank() &&
                    !updatedPortal.serverUrl.startsWith(workingOrigin, ignoreCase = true)
                ) workingOrigin else updatedPortal.serverUrl
                updatedPortal = updatedPortal.copy(
                    serverUrl = nextUrl,
                    status = res.status,
                    expiryDate = res.expiryDate,
                )
            }

            PortalType.M3U_URL -> {
                val (resolvedUrl, parsed) = fetchAndParseM3uUrl(
                    portalId = portal.id,
                    rawUrl = updatedPortal.serverUrl,
                    userAgent = userAgent,
                    favLive = favLive,
                    favMovies = favMovies,
                    favSeries = favSeries,
                )
                val preservedCats = applyLocks(parsed.categories)
                dao.replacePortalCatalog(portal.id, preservedCats, parsed.streams)
                categoriesCount = preservedCats.size
                liveCount = parsed.streams.count { it.contentType == ContentType.LIVE }
                movieCount = parsed.streams.count { it.contentType == ContentType.MOVIE }
                seriesCount = parsed.streams.count { it.contentType == ContentType.SERIES }
                if (epgToLoad.isNullOrBlank()) epgToLoad = parsed.epgUrl
                updatedPortal = updatedPortal.copy(
                    serverUrl = resolvedUrl,
                    status = "Active",
                    epgUrl = epgToLoad.orEmpty(),
                )
                onProgress("DONE", categoriesCount, liveCount, movieCount, seriesCount)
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
                val preservedCats = applyLocks(parsed.categories)
                dao.replacePortalCatalog(portal.id, preservedCats, parsed.streams)
                categoriesCount = preservedCats.size
                liveCount = parsed.streams.count { it.contentType == ContentType.LIVE }
                movieCount = parsed.streams.count { it.contentType == ContentType.MOVIE }
                seriesCount = parsed.streams.count { it.contentType == ContentType.SERIES }
                if (epgToLoad.isNullOrBlank()) epgToLoad = parsed.epgUrl
                updatedPortal = portal.copy(
                    status = "Active",
                    epgUrl = epgToLoad.orEmpty(),
                )
                onProgress("DONE", categoriesCount, liveCount, movieCount, seriesCount)
            }
        }

        val finalized = updatedPortal.copy(
            lastSyncedAt = System.currentTimeMillis(),
            liveCount = liveCount,
            movieCount = movieCount,
            seriesCount = seriesCount,
        )
        dao.updatePortal(finalized)

        SyncSummary(
            portal = finalized,
            liveCount = liveCount,
            movieCount = movieCount,
            seriesCount = seriesCount,
            categoriesCount = categoriesCount,
            epgUrlToLoad = epgToLoad,
        )
    }

    suspend fun loadCategoryOnDemand(
        portal: PortalEntity,
        contentType: ContentType,
        categoryId: String,
        categoryName: String,
        userAgent: String,
    ): Int = withContext(Dispatchers.IO) {
        if (categoryId.isBlank() || categoryId == "ALL" || categoryId == "FAV") return@withContext 0
        val existingCount = dao.countStreamsForCategory(portal.id, contentType, categoryId)
        if (existingCount > 0) return@withContext existingCount

        val favIds = dao.getFavoriteRemoteIds(portal.id, contentType).toSet()
        val fetched = when (portal.type) {
            PortalType.XTREAM -> xtreamClient.fetchCategoryStreams(
                portal = portal,
                contentType = contentType,
                categoryId = categoryId,
                categoryName = categoryName,
                userAgent = userAgent,
                favoriteIds = favIds,
            )
            PortalType.STALKER -> stalkerClient.fetchCategoryStreams(
                portal = portal,
                contentType = contentType,
                categoryId = categoryId,
                categoryName = categoryName,
                userAgent = userAgent,
                favoriteIds = favIds,
                maxPages = 12,
            )
            else -> emptyList()
        }
        if (fetched.isNotEmpty()) {
            fetched.chunked(500).forEach { chunk ->
                dao.insertStreams(chunk)
            }
        }
        fetched.size
    }

    private fun fetchAndParseM3uUrl(
        portalId: Long,
        rawUrl: String,
        userAgent: String,
        favLive: Set<String>,
        favMovies: Set<String>,
        favSeries: Set<String>,
    ): Pair<String, com.example.data.remote.M3uParseResult> {
        val normalized = PortalUrlHelper.normalizeServerUrl(rawUrl)
        val urlCandidates = buildList {
            add(normalized)
            PortalUrlHelper.toggleHttpScheme(normalized)?.let { add(it) }
        }.distinct()
        val uaCandidates = listOf(
            "IPTVSmartersPro",
            userAgent.ifBlank { "IPTVSmartersPro" },
            "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 Chrome/120.0.0.0 Mobile Safari/537.36",
        ).distinct()

        var lastError: Throwable? = null
        for (url in urlCandidates) {
            for (ua in uaCandidates) {
                try {
                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", ua)
                        .header("Accept", "*/*")
                        .build()
                    val parsed = okHttpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            throw IOException("HTTP ${resp.code}")
                        }
                        val rawStream = resp.body?.byteStream()
                            ?: throw IllegalStateException("Empty M3U playlist response")
                        BufferedInputStream(rawStream, 64 * 1024).use { buffered ->
                            buffered.mark(512)
                            val peek = ByteArray(256)
                            val readCount = buffered.read(peek)
                            if (readCount <= 0) {
                                throw IllegalStateException("Empty M3U playlist response")
                            }
                            val head = String(peek, 0, readCount, Charsets.UTF_8).trim().lowercase()
                            if (head.startsWith("<!doctype html") || head.startsWith("<html")) {
                                throw IllegalStateException("Server returned HTML instead of an M3U playlist")
                            }
                            buffered.reset()
                            val result = M3uParser.parse(
                                portalId = portalId,
                                inputStream = buffered,
                                favoriteLiveIds = favLive,
                                favoriteMovieIds = favMovies,
                                favoriteSeriesIds = favSeries,
                            )
                            if (result.streams.isEmpty()) {
                                throw IllegalStateException("No playable channels found in M3U playlist")
                            }
                            result
                        }
                    }
                    return url to parsed
                } catch (e: UnknownHostException) {
                    throw e
                } catch (e: SSLException) {
                    lastError = e
                    break
                } catch (e: ConnectException) {
                    lastError = e
                    break
                } catch (e: Throwable) {
                    lastError = e
                    val msg = e.message.orEmpty()
                    if (!msg.startsWith("HTTP 401") && !msg.startsWith("HTTP 403") && !msg.startsWith("HTTP 406")) {
                        throw e
                    }
                }
            }
        }
        throw (lastError ?: IllegalStateException("Failed to download M3U playlist"))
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
        forceRefresh: Boolean = false,
        seriesEpisodeNumber: Int = 0,
    ): String = withContext(Dispatchers.IO) {
        if (portal != null && portal.type == PortalType.STALKER && item.cmd.isNotBlank()) {
            return@withContext stalkerClient.createLink(
                portal = portal,
                cmd = item.cmd,
                contentType = item.contentType,
                userAgent = userAgent,
                forceRefresh = forceRefresh,
                seriesEpisodeNumber = seriesEpisodeNumber,
            )
        }
        item.streamUrl
    }

    fun buildPlaybackHeaders(portal: PortalEntity?, userAgent: String, streamUrl: String = ""): Map<String, String> {
        return if (portal != null && portal.type == PortalType.STALKER) {
            stalkerClient.buildStreamHeaders(portal, userAgent, streamUrl)
        } else {
            val smartUa = if (userAgent.isBlank() || userAgent.contains("MAG200", ignoreCase = true)) {
                "IPTVSmartersPro"
            } else {
                userAgent
            }
            mapOf(
                "User-Agent" to smartUa,
                "Accept" to "*/*",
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
        if (portal.type == PortalType.STALKER && item.contentType == ContentType.SERIES) {
            return@withContext stalkerClient.fetchSeriesInfo(portal, item.remoteId, item.cmd, userAgent)
        }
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
