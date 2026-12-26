package com.zionhuang.innertube

import com.zionhuang.innertube.models.response.BrowseResponse
import com.zionhuang.innertube.pages.LibraryPage
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalSerializationApi::class)
class LibraryTerminalGridTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private fun page(grid: String) = LibraryPage.continuationFromBrowseResponse(
        json.decodeFromString<BrowseResponse>("""{"responseContext":{},"continuationContents":{"gridContinuation":$grid}}""")
    )

    @Test fun omittedItemsWithExplicitEmptyContinuationIsTerminal() {
        val p = page("""{"continuations":[]}""")
        assertTrue(p.snapshotComplete)
        assertTrue(p.items.isEmpty())
        assertNull(p.continuation)
    }

    @Test fun omittedItemsWithAnUnknownOrLiveContinuationIsNotComplete() {
        assertFalse(page("{}").snapshotComplete)
        val p = page("""{"continuations":[{"nextContinuationData":{"continuation":"owned-next"}}]}""")
        assertFalse(p.snapshotComplete)
        assertEquals("owned-next", p.continuation)
    }
}
