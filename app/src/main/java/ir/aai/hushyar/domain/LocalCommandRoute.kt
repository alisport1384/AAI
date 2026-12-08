package ir.aai.hushyar.domain

/** Explicit local-only command prefixes. Retired document requests are recognized to avoid network calls. */
object LocalCommandRoute {
    private val DOCUMENTS = Regex("(?is)^\\s*(?:از\\s+اسناد(?:م|\\s+من)?|docs)\\s*[:：]\\s*(.*)$")
    private val CALCULATE = Regex("(?is)^\\s*(?:حساب\\s*کن|calc)\\s*[:：]\\s*(.*)$")

    fun removedDocumentsRequest(question: String): String? =
        DOCUMENTS.matchEntire(question)?.groupValues?.get(1)?.trim()

    fun calculate(question: String): String? =
        CALCULATE.matchEntire(question)?.groupValues?.get(1)?.trim()
}
