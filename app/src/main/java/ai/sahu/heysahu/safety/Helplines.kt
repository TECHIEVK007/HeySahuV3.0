package ai.sahu.heysahu.safety

/**
 * Crisis helplines by country (ISO 3166 alpha-2). To add a country, add an entry here; the crisis card and
 * Sahu's spoken message pick it up automatically. Keep numbers to free, 24x7, government or recognised services.
 */
data class Helpline(val name: String, val number: String, val hours: String)

object Helplines {
    private val BY_COUNTRY = mapOf(
        "IN" to Helpline(name = "Tele-MANAS", number = "14416", hours = "24x7, free"),
    )

    /** India's Tele-MANAS when the country isn't listed: the app's primary audience. */
    private const val DEFAULT_COUNTRY = "IN"

    fun forCountry(country: String?): Helpline =
        BY_COUNTRY[country?.uppercase()] ?: BY_COUNTRY.getValue(DEFAULT_COUNTRY)
}
