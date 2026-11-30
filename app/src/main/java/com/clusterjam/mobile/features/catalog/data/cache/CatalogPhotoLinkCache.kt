package com.clusterjam.mobile.features.catalog.data.cache

import com.clusterjam.mobile.features.catalog.domain.model.PhotoLinks
import com.clusterjam.mobile.features.catalog.domain.model.PhotoSlot
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred

/**
 * In-memory TTL cache for 60-second signed photo links. Deduplicates concurrent requests per slot
 * and discards entries [safetyMarginMillis] before expiry.
 */
internal class CatalogPhotoLinkCache(
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
    private val safetyMarginMillis: Long = DEFAULT_SAFETY_MARGIN_MILLIS,
) {
    private val lock = Any()
    private val entries = LinkedHashMap<PhotoSlot, CacheEntry>()
    private val inFlight = HashMap<PhotoSlot, InFlightEntry>()
    private val generation = AtomicLong()

    suspend fun getOrFetch(
        slot: PhotoSlot,
        forceRefresh: Boolean = false,
        fetch: suspend () -> Result<PhotoLinks>,
    ): Result<PhotoLinks> {
        var existingDeferred: CompletableDeferred<Result<PhotoLinks>>? = null
        var ownedDeferred: CompletableDeferred<Result<PhotoLinks>>? = null
        var fetchGeneration = 0L

        synchronized(lock) {
            val currentGeneration = generation.get()
            if (forceRefresh) {
                entries.remove(slot)
            } else {
                val cached = entries[slot]
                if (cached != null) {
                    if (cached.generation == currentGeneration && isFresh(cached.links)) {
                        return Result.success(cached.links)
                    }
                    entries.remove(slot)
                }
                val active = inFlight[slot]
                if (active != null && active.generation == currentGeneration) {
                    existingDeferred = active.deferred
                }
            }
            if (existingDeferred == null) {
                fetchGeneration = currentGeneration
                ownedDeferred = CompletableDeferred()
                inFlight[slot] = InFlightEntry(fetchGeneration, ownedDeferred!!)
            }
        }

        existingDeferred?.let {
            return it.await()
        }

        val deferred = requireNotNull(ownedDeferred)
        val result =
            try {
                fetch()
            } catch (error: CancellationException) {
                synchronized(lock) {
                    if (inFlight[slot]?.deferred === deferred) inFlight.remove(slot)
                }
                deferred.cancel(error)
                throw error
            } catch (error: Exception) {
                Result.failure(error)
            }

        synchronized(lock) {
            if (inFlight[slot]?.deferred === deferred) inFlight.remove(slot)
            val links = result.getOrNull()
            if (links != null && generation.get() == fetchGeneration && isFresh(links)) {
                entries[slot] = CacheEntry(fetchGeneration, links)
                trimIfNeededLocked()
            }
        }
        deferred.complete(result)
        return result
    }

    fun clear() {
        synchronized(lock) {
            generation.incrementAndGet()
            entries.clear()
            inFlight.clear()
        }
    }

    private fun isFresh(links: PhotoLinks): Boolean =
        nowMillis() < links.expiresAtMillis - safetyMarginMillis

    private fun trimIfNeededLocked() {
        while (entries.size > MAX_ENTRIES) {
            val oldest = entries.entries.firstOrNull()?.key ?: break
            entries.remove(oldest)
        }
    }

    private data class CacheEntry(val generation: Long, val links: PhotoLinks)

    private data class InFlightEntry(
        val generation: Long,
        val deferred: CompletableDeferred<Result<PhotoLinks>>,
    )

    companion object {
        const val DEFAULT_SAFETY_MARGIN_MILLIS = 10_000L
        private const val MAX_ENTRIES = 128
    }
}
