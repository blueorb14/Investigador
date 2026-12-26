package com.example.engine.discovery

import com.example.AppInfo
import com.example.engine.discovery.DiscoveryHttpClient.awaitResponse
import com.example.model.AcademicCandidate
import com.example.model.AcademicProviderEndpointConfig
import com.example.model.AcademicProviderId
import com.example.model.AcademicQuotaInfo
import com.example.model.AcademicSearchOutcome
import com.example.model.AcademicSearchProvider
import com.example.model.AcademicSearchRequest
import com.example.model.CandidateState
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.UUID
import javax.net.ssl.SSLException

@JsonClass(generateAdapter = true)
internal data class OpenAlexEnvelope(
    val meta: OpenAlexMeta? = null,
    val results: List<OpenAlexWorkItem>? = null
)

@JsonClass(generateAdapter = true)
internal data class OpenAlexMeta(
    val count: Int? = null,
    val page: Int? = null,
    @Json(name = "per_page") val perPage: Int? = null
)

@JsonClass(generateAdapter = true)
internal data class OpenAlexWorkItem(
    val id: String? = null,
    val doi: String? = null,
    val title: String? = null,
    @Json(name = "display_name") val displayName: String? = null,
    @Json(name = "publication_year") val publicationYear: Int? = null,
    val authorships: List<OpenAlexAuthorship>? = null,
    @Json(name = "primary_location") val primaryLocation: OpenAlexLocation? = null,
    @Json(name = "abstract_inverted_index") val abstractInvertedIndex: Map<String, List<Int>>? = null
)

@JsonClass(generateAdapter = true)
internal data class OpenAlexAuthorship(
    val author: OpenAlexAuthor? = null
)

@JsonClass(generateAdapter = true)
internal data class OpenAlexAuthor(
    @Json(name = "display_name") val displayName: String? = null
)

@JsonClass(generateAdapter = true)
internal data class OpenAlexLocation(
    @Json(name = "landing_page_url") val landingPageUrl: String? = null,
    @Json(name = "pdf_url") val pdfUrl: String? = null,
    val source: OpenAlexSource? = null
)

@JsonClass(generateAdapter = true)
internal data class OpenAlexSource(
    @Json(name = "display_name") val displayName: String? = null
)

class OpenAlexSearchProvider(
    private val endpointConfig: AcademicProviderEndpointConfig = DEFAULT_ENDPOINT,
    private val apiKeyProvider: () -> String? = { null },
    private val client: OkHttpClient? = null,
    private val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build(),
    private val allowLocalAddressesForTesting: Boolean = false
) : AcademicSearchProvider {

    override val providerId: AcademicProviderId = AcademicProviderId.OPENALEX

    private val adapter = moshi.adapter(OpenAlexEnvelope::class.java)

    override suspend fun search(request: AcademicSearchRequest): AcademicSearchOutcome =
        withContext(Dispatchers.IO) {
            val cleanQuery = request.query.trim()
            if (cleanQuery.isEmpty()) {
                return@withContext AcademicSearchOutcome.InvalidQuery(
                    provider = providerId,
                    reason = "La consulta académica no puede estar vacía."
                )
            }

            val baseHttpUrl = endpointConfig.baseUrl.toHttpUrlOrNull()
                ?: return@withContext AcademicSearchOutcome.InvalidQuery(
                    provider = providerId,
                    reason = "Endpoint de OpenAlex no válido."
                )

            if (endpointConfig.requiresHttps && !baseHttpUrl.scheme.equals("https", ignoreCase = true)) {
                return@withContext AcademicSearchOutcome.NetworkError(
                    provider = providerId,
                    message = "Se exige HTTPS para consultar OpenAlex."
                )
            }

            val perPage = request.resultsPerPage?.coerceAtLeast(1) ?: DEFAULT_PER_PAGE_PARAM
            val page = request.page.coerceAtLeast(1)
            val apiKey = apiKeyProvider()?.trim()?.takeIf { it.isNotEmpty() }

            val urlBuilder = baseHttpUrl.newBuilder()
                .addQueryParameter("search", cleanQuery)
                .addQueryParameter("page", page.toString())
                .addQueryParameter("per-page", perPage.toString())

            if (apiKey != null && endpointConfig.sendApiKeyAsQueryParam) {
                urlBuilder.addQueryParameter("api_key", apiKey)
            }

            val reqBuilder = Request.Builder()
                .url(urlBuilder.build())
                .header("User-Agent", "ResearchHub/${AppInfo.PUBLIC_VERSION} (Academic Discovery Client)")
                .header("Accept", "application/json")
                .get()

            if (apiKey != null && !endpointConfig.sendApiKeyAsQueryParam) {
                reqBuilder.header("Authorization", "Bearer $apiKey")
            }

            // Cuando hay API key presente, restringir redirecciones al host autorizado para no filtrarla
            val effectiveClient = client ?: DiscoveryHttpClient.createClient(
                allowLocalAddressesForTesting = allowLocalAddressesForTesting,
                enforceHttps = endpointConfig.requiresHttps,
                allowedHostForCredentials = if (apiKey != null) baseHttpUrl.host else null
            )

            val call = effectiveClient.newCall(reqBuilder.build())
            try {
                call.awaitResponse().use { response ->
                    val quota = AcademicQuotaInfo(
                        limitUsd = response.header("x-ratelimit-limit-usd"),
                        remainingUsd = response.header("x-ratelimit-remaining-usd"),
                        retryAfterSeconds = DiscoveryHttpClient.parseRetryAfterSeconds(
                            response.header("Retry-After")
                        )
                    )

                    if (response.code == 429) {
                        val retryMsg = quota.retryAfterSeconds?.let { " Reintentar en ${it} s." }.orEmpty()
                        val keyHint = if (apiKey == null) {
                            " Puedes configurar una API key propia de OpenAlex en Ajustes si deseas mayor cuota."
                        } else {
                            ""
                        }
                        return@withContext AcademicSearchOutcome.RateLimited(
                            provider = providerId,
                            retryAfterSeconds = quota.retryAfterSeconds,
                            quota = quota,
                            message = "OpenAlex alcanzó temporalmente su límite de cuota (HTTP 429).$retryMsg$keyHint"
                        )
                    }

                    if (response.code == 401 || response.code == 403) {
                        return@withContext AcademicSearchOutcome.AuthError(
                            provider = providerId,
                            httpCode = response.code,
                            message = if (apiKey != null) {
                                "La API key configurada de OpenAlex fue rechazada (HTTP ${response.code}). Puedes actualizarla o eliminarla en Ajustes."
                            } else {
                                "OpenAlex rechazó la solicitud (HTTP ${response.code})."
                            }
                        )
                    }

                    if (!response.isSuccessful) {
                        return@withContext AcademicSearchOutcome.NetworkError(
                            provider = providerId,
                            httpCode = response.code,
                            message = "OpenAlex respondió con HTTP ${response.code}."
                        )
                    }

                    val body = response.body ?: return@withContext AcademicSearchOutcome.NetworkError(
                        provider = providerId,
                        httpCode = response.code,
                        message = "OpenAlex devolvió una respuesta vacía."
                    )

                    val (bytes, truncated) = DiscoveryHttpClient.readLimitedBodyBytes(body.byteStream())
                    if (truncated) {
                        return@withContext AcademicSearchOutcome.NetworkError(
                            provider = providerId,
                            httpCode = response.code,
                            message = "La respuesta de OpenAlex superó el límite de lectura seguro y fue descartada."
                        )
                    }

                    val jsonText = bytes.toString(Charsets.UTF_8)
                    val envelope = try {
                        adapter.fromJson(jsonText)
                    } catch (_: Exception) {
                        return@withContext AcademicSearchOutcome.NetworkError(
                            provider = providerId,
                            httpCode = response.code,
                            message = "OpenAlex devolvió un JSON no válido."
                        )
                    }

                    val results = envelope?.results.orEmpty()
                    val now = System.currentTimeMillis()
                    val candidates = results.mapNotNull { item ->
                        mapItem(item, request.researchId, cleanQuery, now)
                    }

                    val totalCount = envelope?.meta?.count
                    val hasMore = if (totalCount != null) {
                        (page * perPage) < totalCount && results.isNotEmpty()
                    } else {
                        results.size >= perPage
                    }

                    AcademicSearchOutcome.Success(
                        provider = providerId,
                        candidates = candidates,
                        bytesReceived = bytes.size.toLong(),
                        hasMorePages = hasMore,
                        quota = quota
                    )
                }
            } catch (_: CancellationException) {
                call.cancel()
                AcademicSearchOutcome.Cancelled(providerId)
            } catch (_: SocketTimeoutException) {
                AcademicSearchOutcome.NetworkError(
                    provider = providerId,
                    message = "Tiempo de espera agotado al consultar OpenAlex."
                )
            } catch (_: UnknownHostException) {
                AcademicSearchOutcome.NetworkError(
                    provider = providerId,
                    message = "No se pudo resolver el host de OpenAlex. Revisa tu conexión."
                )
            } catch (_: SSLException) {
                AcademicSearchOutcome.NetworkError(
                    provider = providerId,
                    message = "Error de seguridad TLS/HTTPS al conectar con OpenAlex."
                )
            } catch (e: IOException) {
                // Nunca incluir URLs ni claves en mensajes de error
                AcademicSearchOutcome.NetworkError(
                    provider = providerId,
                    message = "Error de conexión con OpenAlex."
                )
            }
        }

    private fun mapItem(
        item: OpenAlexWorkItem,
        researchId: String,
        query: String,
        discoveredAt: Long
    ): AcademicCandidate? {
        val rawTitle = item.title?.takeIf { it.isNotBlank() }
            ?: item.displayName?.takeIf { it.isNotBlank() }
            ?: return null
        val title = CandidateNormalizer.stripMarkup(rawTitle) ?: return null

        val doiRaw = item.doi?.trim()?.takeIf { it.isNotEmpty() }
        val doiNormalized = CandidateNormalizer.normalizeDoi(doiRaw)

        val candidateUrlRaw = item.primaryLocation?.landingPageUrl?.trim()?.takeIf { it.isNotEmpty() }
            ?: doiNormalized?.let { "https://doi.org/$it" }
            ?: item.id?.trim()?.takeIf { it.isNotEmpty() }
        val canonicalUrl = CandidateNormalizer.canonicalizeUrl(candidateUrlRaw)

        val safeUrl = if (canonicalUrl != null) {
            candidateUrlRaw
        } else {
            doiNormalized?.let { CandidateNormalizer.canonicalizeUrl("https://doi.org/$it") }
        }
        val finalCanonicalUrl = CandidateNormalizer.canonicalizeUrl(safeUrl)
        if (finalCanonicalUrl == null && doiNormalized == null) {
            return null
        }

        val authors = item.authorships.orEmpty().mapNotNull { authorship ->
            authorship.author?.displayName?.trim()?.takeIf { it.isNotEmpty() }
        }

        val year = item.publicationYear?.takeIf { it in 1000..2100 }
        val venue = item.primaryLocation?.source?.displayName?.let { CandidateNormalizer.stripMarkup(it) }
        val abstractSnippet = CandidateNormalizer.reconstructOpenAlexAbstract(item.abstractInvertedIndex)

        return AcademicCandidate(
            id = UUID.randomUUID().toString(),
            researchId = researchId,
            providers = listOf(AcademicProviderId.OPENALEX),
            queryOrigin = query,
            title = title,
            authors = authors,
            publicationYear = year,
            venueOrJournal = venue,
            doiRaw = doiRaw,
            doiNormalized = doiNormalized,
            candidateUrl = safeUrl,
            canonicalUrl = finalCanonicalUrl,
            abstractSnippet = abstractSnippet,
            state = CandidateState.DISCOVERED,
            discoveredAt = discoveredAt
        )
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://api.openalex.org/works"
        private const val DEFAULT_PER_PAGE_PARAM = 10

        val DEFAULT_ENDPOINT = AcademicProviderEndpointConfig(
            baseUrl = DEFAULT_BASE_URL,
            requiresHttps = true,
            sendApiKeyAsQueryParam = true
        )
    }
}
