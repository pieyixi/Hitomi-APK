package app.hitomi.gallery

import org.junit.Assert.assertEquals
import org.junit.Test

class PipeTest {
    @Test
    fun `single byte read returns unsigned 0xFF instead of EOF`() {
        val pipe = Pipe(64)
        val writer = Thread {
            pipe.outputStream.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x00.toByte()))
            pipe.outputStream.close()
        }
        writer.start()
        assertEquals(0xFF, pipe.inputStream.read())
        assertEquals(0xD8, pipe.inputStream.read())
        assertEquals(0x00, pipe.inputStream.read())
        assertEquals(-1, pipe.inputStream.read())
        pipe.inputStream.close()
        writer.join(2000)
    }
}
