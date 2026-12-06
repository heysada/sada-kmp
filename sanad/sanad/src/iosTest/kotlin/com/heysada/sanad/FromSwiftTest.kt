package com.heysada.sanad

import kotlinx.serialization.json.JsonPrimitive
import platform.Foundation.NSNumber
import kotlin.test.Test
import kotlin.test.assertEquals

/** Swift's `[String: Any]` arrives as an NSDictionary: its numbers and booleans are NSNumbers. */
class FromSwiftTest {
    @Test fun `a Swift Bool stays a Bool - a Double a Double - an Int a whole number`() {
        val read = fromSwift(mapOf("retry" to NSNumber(bool = false), "amount" to NSNumber(double = 12.5), "count" to NSNumber(long = 3), "order_id" to "A-1"))
        assertEquals(
            mapOf(
                "retry" to JsonPrimitive(false),
                "amount" to JsonPrimitive(12.5),
                "count" to JsonPrimitive(3L),
                "order_id" to JsonPrimitive("A-1"),
            ),
            cleanAttributes(read)!!.toMap(),
        )
    }
}
