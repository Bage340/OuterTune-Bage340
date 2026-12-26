package com.dd3boh.outertune.playback

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

class DownloadManagementSortScopeTest {
    @Test fun truthfulStoredStatusSortUsesRecordedValuesUnknownLastStableIdentity() {
        val old=LocalDateTime.of(2026,1,1,0,0);val recent=old.plusDays(2)
        val a=DownloadManagementItem("a","A",DownloadManagementStatus.READY,null,null,storageEvidence=DownloadStorageEvidence.VERIFIED_FILE,downloadedAt=old,durationSeconds=80)
        val b=DownloadManagementItem("b","B",DownloadManagementStatus.READY,null,null,storageEvidence=DownloadStorageEvidence.COMPLETE_DOWNLOAD_CACHE,downloadedAt=recent,durationSeconds=100)
        val c=DownloadManagementItem("c","C",DownloadManagementStatus.ACTIVE,20,100,storageEvidence=DownloadStorageEvidence.INDEXED_TRANSFER,recentUpdateAt=recent)
        val d=b.copy(id="d",title="B")
        val rows=listOf(d,c,a,b)
        assertEquals(listOf("b","d","a","c"),sortDownloadManagementRows(rows,DownloadManagementSort.DOWNLOADED_DATE).map{it.id})
        assertEquals(listOf("b","d","a","c"),sortDownloadManagementRows(rows,DownloadManagementSort.DURATION).map{it.id})
        assertEquals(listOf("c","a","b","d"),sortDownloadManagementRows(rows,DownloadManagementSort.RECENT_UPDATE).map{it.id})
        assertEquals(DownloadManagementStatus.ACTIVE,sortDownloadManagementRows(rows,DownloadManagementSort.STATUS_TITLE).first().status)
    }
}
