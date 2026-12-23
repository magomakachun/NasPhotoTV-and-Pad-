/*
 * Copyright 2026 SMTM-PH and NasPhotoTV contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package com.nasphoto.tv.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NasDiagRedactionTest {

    @Test
    fun redactsAccessTokenAndUrltokenQuery() {
        val raw = "url=https://nas.example/p/api/v1/stream?token=secret-thumb&size=m " +
            "accessToken=eyJhbGciOiJIUzI1NiJ9.payload.sig AccessToken: raw-token secret=mysecret"
        val masked = NasDiag.redactSensitive(raw)
        assertFalse(masked.contains("secret-thumb"))
        assertFalse(masked.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertFalse(masked.contains("raw-token"))
        assertFalse(masked.contains("mysecret"))
        assertTrue(masked.contains("token=***"))
        assertTrue(masked.contains("size=m"))
    }
}
