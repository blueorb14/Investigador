package com.example

import com.example.engine.discovery.AcademicDiscoveryOrchestrator
import com.example.engine.discovery.CrossrefSearchProvider
import com.example.engine.discovery.OpenAlexSearchProvider
import com.example.model.AcademicProviderEndpointConfig
import com.example.model.AcademicProviderId
import com.example.model.AcademicSearchOutcome
import com.example.model.AcademicSearchRequest
import com.example.model.DiscoveryExecutionConfig
import com.example.model.DiscoverySessionResult
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AcademicProvidersTest {

    @Test
    fun `crossref parses items filters unsafe urls and handles pagination`() = runTest {
        val json = """
            {
              "message": {
                "total-results": 25,
                "items": [
                  {
                    "DOI": "10.1000/SAFE.1",
                    "title": ["Safe <i>Academic</i> Paper"],
                    "author": [{"given": "Ada", "family": "Lovelace"}],
                    "container-title": ["Journal of Testing"],
                    "URL": "https://publisher.example/safe-paper?utm_source=x&id=1",
                    "abstract": "<jats:p>Sample abstract text.</jats:p>",
                    "published": {"date-parts": [[2025, 1, 10]]}
                  },
                  {
                    "title": ["Blocked Internal Host"],
                    "URL": "http://127.0.0.1/admin"
                  }
                ]
              }
            }
        """.trimIndent()

        val client = mockOkHttpClient { req ->
            jsonResponse(
                req = req,
                code = 200,
                body = json,
                headers = mapOf("x-rate-limit-limit" to "1", "x-rate-limit-interval" to "1s")
            )
        }

        val provider = CrossrefSearchProvider(client = client)
        val outcome = provider.search(
            AcademicSearchRequest(researchId = "r1", query = "academic paper", page = 1, resultsPerPage = 10)
        )
        assertTrue(outcome is AcademicSearchOutcome.Success)
        val ok = outcome as AcademicSearchOutcome.Success
        assertEquals(1, ok.candidates.size)
        assertEquals("Safe Academic Paper", ok.candidates.first().title)
        assertEquals("Sample abstract text.", ok.candidates.first().abstractSnippet)
        assertEquals("https://publisher.example/safe-paper?id=1", ok.candidates.first().canonicalUrl)
        assertTrue(ok.hasMorePages)
        assertEquals("1", ok.quota?.rateLimitLimit)
    }

    @Test
    fun `openalex reconstructs inverted abstract sends api key only to openalex and handles 401 without leaking key`() = runTest {
        val secretKey = "SUPER_SECRET_TEST_KEY_12345"
        var capturedUrl = ""
        val okJson = """
            {
              "meta": {"count": 1, "page": 1, "per_page": 10},
              "results": [
                {
                  "id": "https://openalex.org/W999",
                  "doi": "https://doi.org/10.2000/oa.999",
                  "title": "OpenAlex Test Study",
                  "publication_year": 2024,
                  "authorships": [{"author": {"display_name": "Alan Turing"}}],
                  "primary_location": {
                    "landing_page_url": "https://journal.example/oa999",
                    "source": {"display_name": "CS Review"}
                  },
                  "abstract_inverted_index": {
                    "Hello": [0],
                    "academic": [1],
                    "world": [2]
                  }
                }
              ]
            }
        """.trimIndent()

        val okClient = mockOkHttpClient { req ->
            capturedUrl = req.url.toString()
            jsonResponse(req, 200, okJson)
        }
        val okProvider = OpenAlexSearchProvider(
            apiKeyProvider = { secretKey },
            client = okClient
        )
        val okOutcome = okProvider.search(AcademicSearchRequest("r1", "study"))
        assertTrue(okOutcome is AcademicSearchOutcome.Success)
        assertTrue(capturedUrl.contains("api_key=$secretKey"))
        assertEquals("Hello academic world", (okOutcome as AcademicSearchOutcome.Success).candidates.first().abstractSnippet)

        val authFailClient = mockOkHttpClient { req ->
            jsonResponse(req, 401, """{"error":"invalid"}""")
        }
        val authFailOutcome = OpenAlexSearchProvider(
            apiKeyProvider = { secretKey },
            client = authFailClient
        ).search(AcademicSearchRequest("r1", "study"))
        assertTrue(authFailOutcome is AcademicSearchOutcome.AuthError)
        assertFalse((authFailOutcome as AcademicSearchOutcome.AuthError).message.contains(secretKey))
    }

    @Test
    fun `providers reject non-https endpoint when requiresHttps is true`() = runTest {
        val httpConfig = AcademicProviderEndpointConfig(
            baseUrl = "http://api.crossref.org/works",
            requiresHttps = true
        )
        val crossrefOutcome = CrossrefSearchProvider(endpointConfig = httpConfig)
            .search(AcademicSearchRequest("r1", "test"))
        assertTrue(crossrefOutcome is AcademicSearchOutcome.NetworkError)

        val openAlexOutcome = OpenAlexSearchProvider(
            endpointConfig = AcademicProviderEndpointConfig("http://api.openalex.org/works", requiresHttps = true)
        ).search(AcademicSearchRequest("r1", "test"))
        assertTrue(openAlexOutcome is AcademicSearchOutcome.NetworkError)
    }

    @Test
    fun `orchestrator delivers partial results on openalex 429 and blocks requests without consent`() = runTest {
        var crossrefCalls = 0
        var openAlexCalls = 0

        val crossrefClient = mockOkHttpClient { req ->
            crossrefCalls++
            jsonResponse(
                req,
                200,
                """{"message":{"total-results":1,"items":[{"DOI":"10.1000/ok","title":["Surviving Result"],"URL":"https://example.org/ok","published":{"date-parts":[[2025]]}}]}}"""
            )
        }
        val openAlexClient = mockOkHttpClient { req ->
            openAlexCalls++
            jsonResponse(
                req,
                429,
                """{"error":"rate limited"}""",
                headers = mapOf("Retry-After" to "27422", "x-ratelimit-remaining-usd" to "0")
            )
        }

        val orchestrator = AcademicDiscoveryOrchestrator(
            providers = listOf(
                CrossrefSearchProvider(client = crossrefClient),
                OpenAlexSearchProvider(client = openAlexClient)
            )
        )

        // Without explicit consent, ZERO network calls must happen
        val blocked = orchestrator.discover(
            researchId = "r1",
            query = "surviving result",
            enabledProviders = setOf(AcademicProviderId.CROSSREF, AcademicProviderId.OPENALEX),
            consentGranted = false
        )
        assertTrue(blocked is DiscoverySessionResult.ConsentRequired)
        assertEquals(0, crossrefCalls)
        assertEquals(0, openAlexCalls)

        // With consent, OpenAlex 429 must NOT block Crossref results and must NOT loop retries
        val completed = orchestrator.discover(
            researchId = "r1",
            query = "surviving result",
            enabledProviders = setOf(AcademicProviderId.CROSSREF, AcademicProviderId.OPENALEX),
            consentGranted = true,
            config = DiscoveryExecutionConfig(maxApiResultPagesPerProvider = 3, resultsPerApiPage = 5)
        ) as DiscoverySessionResult.Completed

        assertEquals(1, crossrefCalls)
        assertEquals(1, openAlexCalls)
        assertEquals(1, completed.candidates.size)
        val oaSummary = completed.providerSummaries.first { it.provider == AcademicProviderId.OPENALEX }
        assertEquals(27422L, oaSummary.rateLimitedRetryAfterSeconds)
        assertTrue(oaSummary.errorMessage?.contains("429") == true)
    }

    @Test
    fun `providers handle malformed json cleanly without crashing`() = runTest {
        val badClient = mockOkHttpClient { req -> jsonResponse(req, 200, "{not-valid-json") }
        val crOutcome = CrossrefSearchProvider(client = badClient)
            .search(AcademicSearchRequest("r1", "test"))
        val oaOutcome = OpenAlexSearchProvider(client = badClient)
            .search(AcademicSearchRequest("r1", "test"))
        assertTrue(crOutcome is AcademicSearchOutcome.NetworkError)
        assertTrue(oaOutcome is AcademicSearchOutcome.NetworkError)
    }

    private fun mockOkHttpClient(handler: (Request) -> Response): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain -> handler(chain.request()) })
            .build()

    private fun jsonResponse(
        req: Request,
        code: Int,
        body: String,
        headers: Map<String, String> = emptyMap()
    ): Response {
        val builder = Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == 200) "OK" else "ERR")
            .body(body.toResponseBody("application/json".toMediaType()))
        headers.forEach { (k, v) -> builder.header(k, v) }
        return builder.build()
    }
}
