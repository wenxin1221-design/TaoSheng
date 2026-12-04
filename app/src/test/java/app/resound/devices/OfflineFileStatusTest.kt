package app.resound.devices

import app.resound.devices.driver.AudioFileFormat
import app.resound.devices.driver.DeviceTime
import app.resound.devices.driver.FileState
import app.resound.devices.driver.MillisRange
import app.resound.devices.driver.RecordingFile
import org.junit.Assert.assertEquals
import org.junit.Test

class OfflineFileStatusTest {
    private fun file(
        id: String,
        durationMillis: Long,
        bytes: Long,
        liveCovered: List<MillisRange> = emptyList(),
    ) = RecordingFile(
        id = id,
        state = FileState.Complete,
        bytes = bytes,
        format = AudioFileFormat.Opus20,
        start = DeviceTime(epochMillis = 1_764_800_000_000L),
        durationMillis = durationMillis,
        liveCovered = liveCovered,
    )

    private fun transfer(
        key: String,
        fileId: String,
        durationMillis: Long,
        bytes: Long,
        fromMillis: Long,
        toMillis: Long,
        received: Long = 0L,
        imported: Boolean = false,
    ) = DeviceTransfer(
        key = key,
        device = "AA:BB:CC:DD:EE:FF",
        fileId = fileId,
        name = fileId,
        size = bytes,
        startedAt = 1_764_800_000_000L,
        duration = durationMillis,
        format = "Opus",
        fromMillis = fromMillis,
        toMillis = toMillis,
        phoneStart = 1_764_800_000_000L + fromMillis,
        received = received,
        imported = imported,
    )

    @Test
    fun computesImportedPartialCachedAndNotImported() {
        val fullFromTransfers = file("f1", 10_000L, 80_000L)
        val mergedLiveAndOffline = file("f2", 10_000L, 80_000L, liveCovered = listOf(MillisRange(0L, 6_000L)))
        val partialAndCached = file("f3", 10_000L, 80_000L, liveCovered = listOf(MillisRange(0L, 3_000L)))
        val archiveOnlyNotImported = file("f4", 10_000L, 80_000L)

        val statuses = computeOfflineFileStatuses(
            files = listOf(fullFromTransfers, mergedLiveAndOffline, partialAndCached, archiveOnlyNotImported),
            transfers = listOf(
                transfer("k1", "f1", 10_000L, 80_000L, 0L, 10_000L, imported = true),
                // Overlapping liveCovered (0..6000) + offline (4000..10000) -> 100%
                transfer("k2", "f2", 10_000L, 80_000L, 4_000L, 10_000L, imported = true),
                // f3 has 30% live covered + 40_000 bytes (50%) cached pending
                transfer("k3", "f3", 10_000L, 80_000L, 3_000L, 10_000L, received = 40_000L, imported = false),
                // archive-* rows must not be counted as timeline import coverage
                transfer("archive-f4", "f4", 10_000L, 80_000L, 0L, 10_000L, imported = true),
            ),
        )

        assertEquals(OfflineFileStatus(OfflineImportState.Imported, 100, 100), statuses["f1"])
        assertEquals(OfflineFileStatus(OfflineImportState.Imported, 100, 100), statuses["f2"])
        assertEquals(OfflineFileStatus(OfflineImportState.Partial, 30, 50), statuses["f3"])
        assertEquals(OfflineFileStatus(OfflineImportState.NotImported, 0, 0), statuses["f4"])
    }
}
