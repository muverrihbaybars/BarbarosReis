package com.bee.barbarosreis.ses

import java.util.Locale

/**
 * Cümleyi kayıtlı ses parçalarına ve telefonun sesiyle okunacak kısımlara (yol adları) böler.
 * Android'den bağımsızdır; birim denemesinde de kullanılır.
 *
 * anahtarlar: ses-uretim/parcalar.txt'deki anahtar -> dosya adı.
 */
class Parcalayici(anahtarlar: Map<String, String>) {

    sealed class Parca {
        abstract val noktaIle: Boolean
        data class Kayit(val dosya: String, override val noktaIle: Boolean) : Parca()
        data class Metin(val metin: String, override val noktaIle: Boolean) : Parca()
    }

    private val dizin = HashMap<String, String>()
    private val enUzun: Int

    init {
        var m = 1
        for ((a, d) in anahtarlar) {
            val k = kelimeler(a).map { sade(it) }.filter { it.isNotEmpty() }
            if (k.isEmpty()) continue
            dizin[k.joinToString(" ")] = d
            if (k.size > m) m = k.size
        }
        enUzun = m
    }

    val bos: Boolean get() = dizin.isEmpty()

    fun parcala(metin: String): List<Parca> {
        val ham = kelimeler(metin)
        val sozler = ham.map { sade(it) }
        val sonuc = ArrayList<Parca>()
        val bosluk = ArrayList<String>()
        fun bosluguBosalt() {
            if (bosluk.isEmpty()) return
            val s = bosluk.joinToString(" ")
            if (s.any { it.isLetterOrDigit() }) sonuc.add(Parca.Metin(s, sonNokta(bosluk.last())))
            bosluk.clear()
        }
        var i = 0
        while (i < ham.size) {
            if (sozler[i].isEmpty()) { bosluk.add(ham[i]); i++; continue }
            var bulundu = false
            for (n in minOf(enUzun, ham.size - i) downTo 1) {
                val d = dizin[sozler.subList(i, i + n).joinToString(" ")] ?: continue
                bosluguBosalt()
                sonuc.add(Parca.Kayit(d, sonNokta(ham[i + n - 1])))
                i += n
                bulundu = true
                break
            }
            if (!bulundu) { bosluk.add(ham[i]); i++ }
        }
        bosluguBosalt()
        return sonuc
    }

    /** Cümlenin tamamı kayıtlı parçalardan oluşuyor mu? */
    fun tamKayitli(metin: String): Boolean {
        val p = parcala(metin)
        return p.isNotEmpty() && p.all { it is Parca.Kayit }
    }

    companion object {
        private val tr = Locale("tr", "TR")

        /**
         * Sabit komutlar ile bölge yol adı paketini birleştirir. Aynı söz ikisinde de varsa
         * sabit komutun kaydı kullanılır (komutlar özenle denetlendi).
         */
        fun birlestir(temel: Map<String, String>, paket: Map<String, String>): Map<String, String> {
            if (paket.isEmpty()) return temel
            val m = LinkedHashMap<String, String>(temel.size + paket.size)
            m.putAll(paket)
            m.putAll(temel)
            return m
        }
        private fun kelimeler(s: String) = s.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        private fun sonNokta(s: String) = s.endsWith(".") || s.endsWith("!") || s.endsWith("?")
        fun sade(s: String) = s.lowercase(tr).filter { it.isLetterOrDigit() }
    }
}
