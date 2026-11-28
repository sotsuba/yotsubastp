package io.github.sotsuba.yotsubastp.data

import io.github.sotsuba.yotsubastp.fixtures.MemoryPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecentPaymentStoreTest {
    @Test fun keepsOnlyTheLastId() {
        val prefs = MemoryPrefs()
        val store = PrefsRecentPaymentStore(prefs)
        assertNull(store.load())

        store.save("atm")
        store.save("wallet-la")

        assertEquals("wallet-la", PrefsRecentPaymentStore(prefs).load())
    }
}
