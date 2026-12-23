/*
 * Copyright 2026 SMTM-PH and NasPhotoTV contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package com.nasphoto.tv.ui.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryFocusTest {

    @Test
    fun requestBlockIsConsumedExactlyOnceAcrossRepeatedConsumes() {
        val pending = PendingFocus()
        pending.requestBlock(BLOCK_CONTENT)
        val token = pending.token
        assertEquals(1, token)

        var consumeCount = 0
        repeat(6) {
            if (pending.consume(token)) consumeCount++
        }
        assertEquals(1, consumeCount)
        assertNull(pending.direct)
        assertNull(pending.block)
        assertEquals(token, pending.token)
    }

    @Test
    fun sameTokenIsNotReconsumedAndNewTokenTriggersRelocate() {
        val pending = PendingFocus()
        pending.requestBlock(BLOCK_CONTENT)
        val firstToken = pending.token
        assertTrue(pending.consume(firstToken))
        // 同一 token 重复消费恒为 false。
        repeat(5) { assertFalse(pending.consume(firstToken)) }

        // 新请求产生新 token，旧 token 不能清掉新请求。
        pending.requestBlock(BLOCK_CONTENT)
        val secondToken = pending.token
        assertTrue(secondToken > firstToken)
        assertNotNull(pending.block)
        assertFalse(pending.consume(firstToken))
        assertNotNull(pending.block)

        assertTrue(pending.consume(secondToken))
        assertNull(pending.block)
        assertFalse(pending.consume(firstToken))
        assertFalse(pending.consume(secondToken))
        assertEquals(secondToken, pending.token)
    }
}
