package com.heysada.core

// The core against a running profiles service (the local stack), not a stand-in: identify with a
// real user hash, events and consent behind it, under an org that enforces verification; then a
// wrong hash, refused. Skipped unless `-Plive.profiles=<file>` names {url, key, user, hash}
// (tasks/456-sdk-foundations/run-slice5.py writes it and checks what landed).

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class LiveProfilesRun {
    @Test
    fun theCoreAgainstARunningProfilesService() =
        runTest {
            val path = System.getProperty("live.profiles").orEmpty()
            if (path.isEmpty()) return@runTest
            val live = CoreJson.parseToJsonElement(File(path).readText()).jsonObject
            fun arg(k: String) = live.getValue(k).jsonPrimitive.content

            fun profiles(store: KeyValueStore) =
                Profiles(arg("url"), arg("key"), Identity(store, "live"), store, "live", HttpClient(OkHttp))

            val good = profiles(MemoryStore())
            good.identify(arg("user"), email = "live@example.com", attributes = mapOf("plan" to "pro"), userHash = arg("hash"))
            good.track("live.opened")
            good.track("live.checkout", mapOf("total" to 3))
            good.setConsent("push", true)
            val sent = good.flush()
            println("LIVE good: $sent")
            assertEquals(Flushed(sent = 4, later = false), sent)

            val forged = profiles(MemoryStore())
            forged.identify(arg("user"), userHash = "0".repeat(64))
            forged.track("live.forged")
            val refused = forged.flush()
            println("LIVE forged hash: $refused, queue left ${forged.queue.size()}")
            assertEquals(Flushed(sent = 0, later = false), refused) // 401: dropped, not retried
            assertEquals(0, forged.queue.size())

            val bare = profiles(MemoryStore())
            bare.identify(arg("user"))
            println("LIVE no hash under enforcement: ${bare.flush()}")
        }
}
