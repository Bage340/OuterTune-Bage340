package com.dd3boh.outertune.utils.cipher

import android.app.Application
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlinx.coroutines.runBlocking

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class PlayerCipherTimestampTest {
    @Test
    fun timestampsBelongOnlyToMatchingPlayersAndTheirAliases() {
        val configs = PlayerCipherConfigStore.parse(JSONObject("""{
          "schemaVersion":1,"players":{
            "5203c085":{"sig":"rb(2,3435,INPUT)","nClass":"bo","sts":20732,"aliases":["df6bd35f"]},
            "9c249f6f":{"sig":"Tl(48,5831,INPUT)","nClass":"W_","sts":20602}
          }
        }"""))
        assertEquals(20732, configs["5203c085"]?.signatureTimestamp)
        assertEquals(20732, configs["df6bd35f"]?.signatureTimestamp)
        assertEquals(20602, configs["9c249f6f"]?.signatureTimestamp)
        assertNull(configs["ffffffff"]?.signatureTimestamp)
    }

    @Test
    fun absentOrMalformedTimestampsDoNotBorrowADefault() {
        for (value in listOf(null, "0", "-1", "2147483648", "20732.5", "\"20732\"", "null")) {
            val timestamp = value?.let { ",\"sts\":$it" }.orEmpty()
            val table = JSONObject("""{"schemaVersion":1,"players":{
                "5203c085":{"sig":"rb(2,3435,INPUT)","nClass":"bo"$timestamp}
            }}""")
            val config = PlayerCipherConfigStore.parse(table)["5203c085"]
            assertEquals("rb", config?.sigFuncName)
            assertNull(config?.signatureTimestamp)
        }
    }

    @Test
    fun fetcherUsesOnlyTheObservedPlayerHash() = runBlocking {
        val configs = PlayerCipherConfigStore.parse(JSONObject("""{
          "schemaVersion":1,"players":{
            "5203c085":{"sig":"rb(2,3435,INPUT)","nClass":"bo","sts":20732,"aliases":["df6bd35f"]},
            "9c249f6f":{"sig":"Tl(48,5831,INPUT)","nClass":"W_","sts":20602}
          }
        }"""))
        for ((hash, timestamp) in listOf("5203c085" to 20732, "df6bd35f" to 20732, "9c249f6f" to 20602, "ffffffff" to null)) {
            assertEquals(timestamp, PlayerJsFetcher.getSignatureTimestamp("test",
                fetchPlayer = { PlayerJsFetcher.PlayerJs(hash, "fixture", false) },
                configForHash = configs::get,
            ))
        }
    }
}
