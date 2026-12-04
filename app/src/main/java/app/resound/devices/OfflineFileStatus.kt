package app.resound.devices

import app.resound.devices.driver.RecordingFile

internal enum class OfflineImportState {
    /** 已全部导入（含实时收音覆盖或离线导入完成）。 */
    Imported,
    /** 已导入部分片段，或已有本地下载缓存。 */
    Partial,
    /** 尚未导入。 */
    NotImported,
}

internal data class OfflineFileStatus(
    val importState: OfflineImportState,
    val coveredPercent: Int,
    val cachedPercent: Int,
)

internal fun computeOfflineFileStatuses(
    files: List<RecordingFile>,
    transfers: List<DeviceTransfer>,
): Map<String, OfflineFileStatus> = files.associate { file ->
    val duration = (file.durationMillis ?: 0L).coerceAtLeast(0L)
    val startMs = file.start.epochMillis
    val matching = transfers.filter { row ->
        !row.key.startsWith("archive-") &&
            row.fileId == file.id &&
            row.size == file.bytes &&
            row.startedAt == startMs &&
            row.duration == file.durationMillis
    }

    val ranges = buildList {
        file.liveCovered.forEach { r ->
            val from = r.fromMillis.coerceAtLeast(0L)
            val to = if (duration > 0) r.toMillis.coerceAtMost(duration) else r.toMillis
            if (to > from) add(from to to)
        }
        matching.filter { it.imported }.forEach { row ->
            val from = row.fromMillis.coerceAtLeast(0L)
            val to = if (duration > 0) row.toMillis.coerceAtMost(duration) else row.toMillis
            if (to > from) add(from to to)
        }
    }.sortedWith(compareBy({ it.first }, { it.second }))

    var coveredMs = 0L
    var curStart = -1L
    var curEnd = -1L
    for ((from, to) in ranges) {
        if (curEnd < 0L) {
            curStart = from
            curEnd = to
        } else if (from <= curEnd) {
            curEnd = maxOf(curEnd, to)
        } else {
            coveredMs += curEnd - curStart
            curStart = from
            curEnd = to
        }
    }
    if (curEnd >= 0L) coveredMs += curEnd - curStart

    val coveredPercent = when {
        duration <= 0L -> if (matching.any { it.imported }) 100 else 0
        coveredMs >= duration -> 100
        coveredMs <= 0L -> 0
        else -> ((coveredMs * 100) / duration).toInt().coerceIn(1, 99)
    }

    val totalBytes = (file.bytes ?: 0L).coerceAtLeast(0L)
    val pendingBytes = matching.filterNot { it.imported }.maxOfOrNull { it.received } ?: 0L
    val cachedPercent = when {
        coveredPercent >= 100 -> 100
        totalBytes <= 0L || pendingBytes <= 0L -> 0
        pendingBytes >= totalBytes -> 100
        else -> ((pendingBytes * 100) / totalBytes).toInt().coerceIn(1, 99)
    }

    val state = when {
        coveredPercent >= 100 -> OfflineImportState.Imported
        coveredMs > 0L || cachedPercent > 0 -> OfflineImportState.Partial
        else -> OfflineImportState.NotImported
    }
    file.id to OfflineFileStatus(state, coveredPercent, cachedPercent)
}
