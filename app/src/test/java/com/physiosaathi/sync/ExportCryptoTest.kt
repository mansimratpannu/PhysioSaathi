package com.physiosaathi.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExportCryptoTest {

    @Test fun `round trip with the right password`() {
        val sealed = ExportCrypto.encrypt("""{"hello":"world"}""", "correct horse".toCharArray())
        assertEquals("""{"hello":"world"}""", ExportCrypto.decrypt(sealed, "correct horse".toCharArray()))
    }

    @Test fun `wrong password opens nothing`() {
        val sealed = ExportCrypto.encrypt("secret", "right".toCharArray())
        assertNull(ExportCrypto.decrypt(sealed, "wrong".toCharArray()))
    }

    @Test fun `a file that is not an export is refused`() {
        assertNull(ExportCrypto.decrypt("just some text", "right".toCharArray()))
    }
}
