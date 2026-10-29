package ai.sahu.heysahu.safety

/**
 * Crisis support by country (ISO 3166 alpha-2). To add a country, add an entry to [BY_COUNTRY]; the crisis card and
 * Sahu's spoken message pick it up. Keep to free, 24x7, government or recognised services.
 * Countries not listed get [GENERIC]: their local emergency number / a trusted person, plus findahelpline.com.
 */
data class Helpline(
    val name: String,
    /** null = no single number for this country; [url] is offered instead. */
    val number: String?,
    val hours: String,
    val url: String? = null,
)

object Helplines {
    private val BY_COUNTRY = mapOf(
        "IN" to Helpline(name = "Tele-MANAS", number = "14416", hours = "24x7, free"),
    )

    /** Worldwide directory of free, confidential helplines. */
    const val FIND_A_HELPLINE_URL = "https://findahelpline.com"

    val GENERIC = Helpline(name = "your local emergency number", number = null, hours = "", url = FIND_A_HELPLINE_URL)

    fun forCountry(country: String?): Helpline = BY_COUNTRY[country?.uppercase()] ?: GENERIC
}
