package tr.ilacsayim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature

class MagazaTest {
    private val gun = 24L * 60 * 60 * 1000
    private val simdi = 1_800_000_000_000L

    @Test fun abonelikVarsaSureUzar() {
        assertEquals(simdi + 14 * gun, Magaza.bitis(0, simdi, true))
        assertEquals(simdi + 14 * gun, Magaza.bitis(simdi + 3 * gun, simdi, true))
    }

    @Test fun abonelikBitinceEnCokBirGunKalir() {
        val b = Magaza.bitis(simdi + 14 * gun, simdi, false)
        assertEquals(simdi + gun, b)
        // Sonraki sorgular bitişi ileri atmaz
        assertEquals(b, Magaza.bitis(b, simdi + gun / 2, false))
    }

    @Test fun hicAboneOlmayanAcilmaz() = assertEquals(0L, Magaza.bitis(0, simdi, false))

    @Test fun imza() {
        val k = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val veri = """{"productId":"ilac_sayim_tam","purchaseState":0}"""
        val imza = Signature.getInstance("SHA1withRSA").run { initSign(k.private); update(veri.toByteArray()); sign() }
        assertTrue(Magaza.imzaDogru(k.public.encoded, veri, imza))
        assertFalse(Magaza.imzaDogru(k.public.encoded, veri.replace("0", "1"), imza))
        assertFalse(Magaza.imzaDogru(k.public.encoded, veri, ByteArray(0)))
        assertFalse(Magaza.imzaDogru(ByteArray(0), veri, imza))
    }

    @Test fun donem() {
        assertEquals("yıl", Magaza.donem("P1Y"))
        assertEquals("ay", Magaza.donem("P1M"))
        assertEquals("6 ay", Magaza.donem("P6M"))
        assertEquals("", Magaza.donem("bozuk"))
    }
}
