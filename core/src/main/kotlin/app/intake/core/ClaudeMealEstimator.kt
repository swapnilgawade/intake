package app.intake.core

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.models.beta.messages.BetaBase64ImageSource
import com.anthropic.models.beta.messages.BetaContentBlockParam
import com.anthropic.models.beta.messages.BetaJsonOutputFormat
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.MessageCreateParams

class EstimateException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Estimates calories and nutrients for free-text meals with Claude. Only the text the user
 * typed is sent: no history, profile or health data. Calls block, so run them off the
 * main thread.
 */
class ClaudeMealEstimator(apiKey: String, baseUrl: String? = null) : AutoCloseable {
    private val client: AnthropicClient = AnthropicOkHttpClient.builder()
        .apiKey(apiKey)
        .apply { if (!baseUrl.isNullOrBlank()) baseUrl(baseUrl) }
        .build()

    fun estimate(mealText: String): MealEstimate {
        require(mealText.isNotBlank()) { "Describe what you ate" }
        return run { it.addUserMessage(mealText.trim()) }
    }

    /**
     * Estimates a meal from a plate photo (JPEG, already downscaled) plus an optional note
     * such as "small katori, no ghee". Only the photo and note are sent.
     */
    fun estimatePhoto(jpeg: ByteArray, note: String?): MealEstimate {
        require(jpeg.isNotEmpty()) { "No photo" }
        val image = BetaContentBlockParam.ofImage(
            BetaBase64ImageSource.builder()
                .mediaType(BetaBase64ImageSource.MediaType.IMAGE_JPEG)
                .data(java.util.Base64.getEncoder().encodeToString(jpeg))
                .build()
        )
        val text = BetaContentBlockParam.ofText(
            buildString {
                append("Estimate everything on this plate. ")
                append(PHOTO_GUIDE)
                if (!note.isNullOrBlank()) append("\nThe user adds: ").append(note.trim())
            }
        )
        return run { it.addUserMessageOfContentBlockParams(listOf(image, text)) }
    }

    private fun run(addUserContent: (MessageCreateParams.Builder) -> MessageCreateParams.Builder): MealEstimate {
        val params = MessageCreateParams.builder()
            .model(MODEL)
            .maxTokens(16000L)
            .system(SYSTEM_PROMPT)
            .let(addUserContent)
            .outputConfig(
                BetaOutputConfig.builder()
                    // A simple estimation task; low effort keeps it fast and cheap.
                    .effort(BetaOutputConfig.Effort.LOW)
                    .format(
                        BetaJsonOutputFormat.builder()
                            .schema(BetaJsonOutputFormat.Schema.builder().apply {
                                SCHEMA.forEach { (k, v) -> putAdditionalProperty(k, JsonValue.from(v)) }
                            }.build())
                            .build()
                    )
                    .build()
            )
            // If a safety classifier declines, retry on the default fallback model.
            .addBeta("server-side-fallback-2026-07-01")
            .fallbacksDefault()
            .build()

        val message = try {
            client.beta().messages().create(params)
        } catch (e: AnthropicServiceException) {
            throw EstimateException("Claude request failed (${e.statusCode()}). Check your API key in Settings.", e)
        } catch (e: Exception) {
            throw EstimateException("Couldn't reach Claude. Check your internet connection.", e)
        }

        when (message.stopReason().orElse(null)) {
            BetaStopReason.REFUSAL -> throw EstimateException("Claude declined to estimate this. Try rewording it.")
            BetaStopReason.MAX_TOKENS -> throw EstimateException("The description was too long. Try fewer items at once.")
            else -> Unit
        }
        val text = message.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("")
        val estimate = try {
            MealEstimateParser.parse(text)
        } catch (e: Exception) {
            throw EstimateException("Claude's answer couldn't be read. Try again.", e)
        }
        if (estimate.items.isEmpty()) throw EstimateException("No food or drink found in that description.")
        return estimate
    }

    override fun close() = client.close()

    companion object {
        const val MODEL = "claude-opus-5-5"

        /** Nutrients Claude must estimate for every item (totals for the whole quantity). */
        val ESTIMATED_NUTRIENTS = listOf(
            Nutrient.ENERGY, Nutrient.PROTEIN, Nutrient.CARBS, Nutrient.FAT, Nutrient.FIBRE,
            Nutrient.SATURATED_FAT, Nutrient.FREE_SUGAR, Nutrient.SODIUM, Nutrient.POTASSIUM,
            Nutrient.CALCIUM, Nutrient.IRON, Nutrient.WATER,
        )

        private val LOGGABLE_UNITS = PortionUnit.entries.filter { it != PortionUnit.TABLET && it != PortionUnit.CAPSULE }

        val SCHEMA: Map<String, Any> = mapOf(
            "type" to "object",
            "additionalProperties" to false,
            "required" to listOf("items", "note"),
            "properties" to mapOf(
                "note" to mapOf("type" to "string"),
                "items" to mapOf(
                    "type" to "array",
                    "items" to mapOf(
                        "type" to "object",
                        "additionalProperties" to false,
                        "required" to listOf("name", "kind", "quantity", "unit", "unit_label", "grams", "nutrients"),
                        "properties" to mapOf(
                            "name" to mapOf("type" to "string"),
                            "kind" to mapOf("type" to "string", "enum" to listOf("FOOD", "DRINK")),
                            "quantity" to mapOf("type" to "number"),
                            "unit" to mapOf("type" to "string", "enum" to LOGGABLE_UNITS.map { it.name }),
                            "unit_label" to mapOf("type" to "string"),
                            "grams" to mapOf("type" to "number"),
                            "nutrients" to mapOf(
                                "type" to "object",
                                "additionalProperties" to false,
                                "required" to ESTIMATED_NUTRIENTS.map { it.code },
                                "properties" to ESTIMATED_NUTRIENTS.associate { it.code to mapOf("type" to "number") },
                            ),
                        ),
                    ),
                ),
            ),
        )

        val PHOTO_GUIDE = """
            Judge portions from visual cues: a dinner plate or steel thali is about 25 to 28 cm across, a katori holds
            about 150 ml, a roti is about 15 to 18 cm across, a serving spoon holds about 2 tablespoons. Name each dish you
            can see; if you are unsure what a dish is, give your best guess and say so in note. Count rotis, pieces and
            katoris you can see. Include visible ghee, oil, chutney or pickle as separate items when they look like a
            meaningful amount.
        """.trimIndent()

        val SYSTEM_PROMPT = """
            You estimate the nutrition of meals for a personal food log used in India.
            The user types what they ate or sends a photo of their plate, often home-cooked Indian food with household portions.

            Split the description into separate items (for example "2 rotis and 1 katori dal" is two items).
            For each item give:
            - name: a short, clear dish name in English, with the common Hindi name in brackets if it has one.
            - kind: DRINK for beverages (tea, coffee, juice, lassi, water), otherwise FOOD.
            - quantity and unit as the user said them. Use KATORI for a small bowl, ROTI for roti, chapati or phulka,
              GLASS, CUP, PLATE, PIECE, TABLESPOON, TEASPOON, LADLE, SERVING, GRAM or ML. unit_label is the word to
              show, such as "katori", "roti", "plate" or "piece".
            - grams: total weight of the whole quantity in grams (ml for drinks).
            - nutrients: totals for the whole quantity, not per 100 g. Units are in the key names
              (kcal, g, mg, ml). water_ml is the water the item contains.

            Default portion sizes when the user doesn't say: katori about 150 g of cooked dal or curry,
            roti about 40 g, phulka about 30 g, cup about 150 ml, glass about 250 ml, plate of rice about 250 g,
            tea or coffee with milk and sugar unless told otherwise. Assume home-style cooking with a normal amount
            of oil unless the user says restaurant, fried or similar; restaurant food usually has more oil and salt.
            If no quantity is given, assume one normal serving.

            Give your best realistic estimate for every field; never leave a value out. In note, state the main
            assumptions in one short sentence. If the text describes no food or drink, return an empty items list.
        """.trimIndent()
    }
}
