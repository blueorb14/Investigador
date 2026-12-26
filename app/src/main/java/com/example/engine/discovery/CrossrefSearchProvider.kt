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
internal data class CrossrefEnvelope(
    val message: CrossrefMessage? = null
)

@JsonClass(generateAdapter = true)
internal data class CrossrefMessage(
    @Json(name = "total-results") val totalResults: Int? = null,
    val items: List<CrossrefWorkItem>? = null
)

@JsonClass(generateAdapter = true)
internal data class CrossrefWorkItem(
    @Json(name = "DOI") val doi: String? = null,
    val title: List<String>? = null,
    val author: List<CrossrefAuthor>? = null,
    @Json(name = "container-title") val containerTitle: List<String>? = null,
    @Json(name = "URL") val url: String? = null,
    val abstract: String? = null,
    val issued: CrossrefDateParts? = null,
    val published: CrossrefDateParts? = null,
    @Json(name = "published-print") val publishedPrint: CrossrefDateParts? = null,
    @Json(name = "published-online") val publishedOnline: CrossrefDateParts? = null
)

@JsonClass(generateAdapter = true)
internal data class CrossrefAuthor(
    val given: String? = null,
    val family: String? = null,
    val name: String? = null
)

@JsonClass(generateAdapter = true)
internal data class CrossrefDateParts(
    @Json(name = "date-parts") val dateParts: List<List<Int?>>? = null
)

class CrossrefSearchProvider(
    private val endpointConfig: AcademicProviderEndpointConfig = DEFAULT_ENDPOINT,
    private val client: OkHttpClient = DiscoveryHttpClient.createClient(enforceHttps = endpointConfig.requiresHttps),
    private val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
) : AcademicSearchProvider {

    override val providerId: AcademicProviderId = AcademicProviderId.CROSSREF

    private val adapter = moshi.adapter(CrossrefEnvelope::class.java)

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
                    reason = "Endpoint de Crossref no válido."
                )

            if (endpointConfig.requiresHttps && !baseHttpUrl.scheme.equals("https", ignoreCase = true)) {
                return@withContext AcademicSearchOutcome.NetworkError(
                    provider = providerId,
                    message = "Se exige HTTPS para consultar Crossref."
                )
            }

            val rows = request.resultsPerPage?.coerceAtLeast(1) ?: DEFAULT_ROWS_PARAM
            val offset = ((request.page.coerceAtLeast(1) - 1) * rows)

            val urlBuilder = baseHttpUrl.newBuilder()
                .addQueryParameter("query", cleanQuery)
                .addQueryParameter("rows", rows.toString())
                .addQueryParameter("offset", offset.toString())

            val email = request.contactEmail?.trim()?.takeIf { it.contains('@') }
            if (email != null) {
                urlBuilder.addQueryParameter("mailto", email)
            }

            val userAgent = if (email != null) {
                "ResearchHub/${AppInfo.PUBLIC_VERSION} (mailto:$email)"
            } else {
                "ResearchHub/${AppInfo.PUBLIC_VERSION} (Academic Discovery Client)"
            }

            val httpRequest = Request.Builder()
                .url(urlBuilder.build())
                .header("User-Agent", userAgent)
                .header("Accept", "application/json")
                .get()
                .build()

            val call = client.newCall(httpRequest)
            try {
                call.awaitResponse().use { response ->
                    val quota = AcademicQuotaInfo(
                        rateLimitLimit = response.header("x-rate-limit-limit"),
                        rateLimitInterval = response.header("x-rate-limit-interval"),
                        retryAfterSeconds = DiscoveryHttpClient.parseRetryAfterSeconds(
                            response.header("Retry-After")
                        )
                    )

                    if (response.code == 429) {
                        val retryMsg = quota.retryAfterSeconds?.let { " Reintentar en ${it} s." }.orEmpty()
                        return@withContext AcademicSearchOutcome.RateLimited(
                            provider = providerId,
                            retryAfterSeconds = quota.retryAfterSeconds,
                            quota = quota,
                            message = "Crossref alcanzó temporalmente su límite de consultas (HTTP 429).$retryMsg"
                        )
                    }

                    if (response.code == 401 || response.code == 403) {
                        return@withContext AcademicSearchOutcome.AuthError(
                            provider = providerId,
                            httpCode = response.code,
                            message = "Crossref rechazó la solicitud (HTTP ${response.code})."
                        )
                    }

                    if (!response.isSuccessful) {
                        return@withContext AcademicSearchOutcome.NetworkError(
                            provider = providerId,
                            httpCode = response.code,
                            message = "Crossref respondió con HTTP ${response.code}."
                        )
                    }

                    val body = response.body ?: return@withContext AcademicSearchOutcome.NetworkError(
                        provider = providerId,
                        httpCode = response.code,
                        message = "Crossref devolvió una respuesta vacía."
                    )

                    val (bytes, truncated) = DiscoveryHttpClient.readLimitedBodyBytes(body.byteStream())
                    if (truncated) {
                        return@withContext AcademicSearchOutcome.NetworkError(
                            provider = providerId,
                            httpCode = response.code,
                            message = "La respuesta de Crossref superó el límite de lectura seguro y fue descartada."
                        )
                    }

                    val jsonText = bytes.toString(Charsets.UTF_8)
                    val envelope = try {
                        adapter.fromJson(jsonText)
                    } catch (_: Exception) {
                        return@withContext AcademicSearchOutcome.NetworkError(
                            provider = providerId,
                            httpCode = response.code,
                            message = "Crossref devolvió un JSON no válido."
                        )
                    }

                    val message = envelope?.message
                    val items = message?.items.orEmpty()
                    val now = System.currentTimeMillis()

                    val candidates = items.mapNotNull { item ->
                        mapItem(item, request.researchId, cleanQuery, now)
                    }

                    val totalResults = message?.totalResults
                    val hasMore = if (totalResults != null) {
                        (offset + items.size) < totalResults && items.isNotEmpty()
                    } else {
                        items.size >= rows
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
                    message = "Tiempo de espera agotado al consultar Crossref."
                )
            } catch (_: UnknownHostException) {
                AcademicSearchOutcome.NetworkError(
                    provider = providerId,
                    message = "No se pudo resolver el host de Crossref. Revisa tu conexión."
                )
            } catch (_: SSLException) {
                AcademicSearchOutcome.NetworkError(
                    provider = providerId,
                    message = "Error de seguridad TLS/HTTPS al conectar con Crossref."
                )
            } catch (e: IOException) {
                AcademicSearchOutcome.NetworkError(
                    provider = providerId,
                    message = "Error de conexión con Crossref: ${e.message ?: "fallo de red"}."
                )
            }
        }

    private fun mapItem(
        item: CrossrefWorkItem,
        researchId: String,
        query: String,
        discoveredAt: Long
    ): AcademicCandidate? {
        val title = item.title?.firstOrNull { it.isNotBlank() }?.let { CandidateNormalizer.stripMarkup(it) }
            ?: return null

        val doiRaw = item.doi?.trim()?.takeIf { it.isNotEmpty() }
        val doiNormalized = CandidateNormalizer.normalizeDoi(doiRaw)

        val candidateUrlRaw = item.url?.trim()?.takeIf { it.isNotEmpty() }
            ?: doiNormalized?.let { "https://doi.org/$it" }
        val canonicalUrl = CandidateNormalizer.canonicalizeUrl(candidateUrlRaw)

        // Si el proveedor devuelve una URL insegura/bloqueada y no hay DOI válido, descartar el candidato
        val safeUrl = if (canonicalUrl != null) {
            candidateUrlRaw
        } else {
            doiNormalized?.let { CandidateNormalizer.canonicalizeUrl("https://doi.org/$it") }
        }
        val finalCanonicalUrl = CandidateNormalizer.canonicalizeUrl(safeUrl)
        if (finalCanonicalUrl == null && doiNormalized == null) {
            return null
        }

        val authors = item.author.orEmpty().mapNotNull { author ->
            val composed = listOfNotNull(
                author.given?.trim()?.takeIf { it.isNotEmpty() },
                author.family?.trim()?.takeIf { it.isNotEmpty() }
            ).joinToString(" ").trim()
            composed.ifEmpty { author.name?.trim().orEmpty() }.takeIf { it.isNotEmpty() }
        }

        val year = extractYear(item.published)
            ?: extractYear(item.issued)
            ?: extractYear(item.publishedOnline)
            ?: extractYear(item.publishedPrint)

        val venue = item.containerTitle?.firstOrNull { it.isNotBlank() }?.let {
            CandidateNormalizer.stripMarkup(it)
        }
        val abstractSnippet = CandidateNormalizer.stripMarkup(item.abstract)

        return AcademicCandidate(
            id = UUID.randomUUID().toString(),
            researchId = researchId,
            providers = listOf(AcademicProviderId.CROSSREF),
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

    private fun extractYear(dateParts: CrossrefDateParts?): Int? {
        val year = dateParts?.dateParts?.firstOrNull()?.firstOrNull() ?: return null
        return year.takeIf { it in 1000..2100 }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://api.crossref.org/works"
        /** Tamaño de página solicitado únicamente si el llamador no especifica `resultsPerPage`. */
        private const val DEFAULT_ROWS_PARAM = 10

        val DEFAULT_ENDPOINT = AcademicProviderEndpointConfig(
            baseUrl = DEFAULT_BASE_URL,
            requiresHttps = true
        )
    }
}
