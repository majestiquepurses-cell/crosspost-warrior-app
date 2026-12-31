package com.example

import com.example.data.AppCheckMode
import com.example.data.appCheckMode
import org.junit.Assert.assertEquals
import org.junit.Test

class AppCheckConfigurationTest {
    @Test
    fun debugUsesDebugProviderWithoutEmbeddedToken() {
        assertEquals(AppCheckMode.DEBUG, appCheckMode(isDebugBuild = true))
    }

    @Test
    fun releaseUsesPlayIntegrityProvider() {
        assertEquals(AppCheckMode.PLAY_INTEGRITY, appCheckMode(isDebugBuild = false))
    }
}
