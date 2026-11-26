package com.canbagi.protocol

/**
 * ADR-004: seq (1 bayt, mod-256) taşma/başa dönme yönetimi ve (kisa_id, seq) + age_min karşılaştırması.
 */
object SeqWrapHelper {

    /**
     * Bir sonraki mod-256 sıra numarasını üretir (255 -> 0).
     */
    fun nextSeq(currentSeq: Int): Int {
        if (currentSeq !in ProtocolConstants.SEQ_MIN..ProtocolConstants.SEQ_MAX) {
            throw ProtocolException("Geçersiz seq: $currentSeq")
        }
        return (currentSeq + 1) and 0xFF
    }

    /**
     * İki sighting kaydından hangisinin daha yeni olduğunu (age_min birincil, mod-256 seq ikincil) belirler.
     * Dönüş: >0 ise candidate daha yeni, 0 ise eşdeğer, <0 ise current daha yeni.
     */
    fun compareFreshness(
        currentSeq: Int,
        currentAgeMinutes: Int,
        candidateSeq: Int,
        candidateAgeMinutes: Int
    ): Int {
        validateSeqAge(currentSeq, currentAgeMinutes)
        validateSeqAge(candidateSeq, candidateAgeMinutes)

        if (candidateAgeMinutes != currentAgeMinutes) {
            return candidateAgeMinutes.compareTo(currentAgeMinutes)
        }
        // Aynı dakika içindeyse mod-256 dairesel fark (-128..+127)
        val diff = (candidateSeq - currentSeq) and 0xFF
        return when {
            diff == 0 -> 0
            diff < 128 -> 1
            else -> -1
        }
    }

    /**
     * Yaş alanını taşma olmadan uint16 üst sınırına (65535 dk) doyurarak artırır.
     */
    fun saturateAgeMinutes(elapsedMinutes: Long): Int {
        if (elapsedMinutes < 0L) {
            throw ProtocolException("elapsedMinutes negatif olamaz: $elapsedMinutes")
        }
        return elapsedMinutes.coerceAtMost(ProtocolConstants.AGE_MIN_UPPER.toLong()).toInt()
    }

    private fun validateSeqAge(seq: Int, ageMinutes: Int) {
        if (seq !in ProtocolConstants.SEQ_MIN..ProtocolConstants.SEQ_MAX) {
            throw ProtocolException("Geçersiz seq: $seq")
        }
        if (ageMinutes !in ProtocolConstants.AGE_MIN_LOWER..ProtocolConstants.AGE_MIN_UPPER) {
            throw ProtocolException("Geçersiz ageMinutes: $ageMinutes")
        }
    }
}
