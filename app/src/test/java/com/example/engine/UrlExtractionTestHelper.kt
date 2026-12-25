package com.example.engine

internal object UrlExtractionTestHelper {
    fun parseHtml(
        html: String,
        url: String,
        rawBodyBytes: Int? = html.toByteArray(Charsets.UTF_8).size,
        downloadTruncated: Boolean = false
    ): ExtractionResult =
        UrlExtractor().parseHtmlDocument(
            html = html,
            originalUrl = url,
            finalUrl = url,
            httpStatusCode = 200,
            mimeType = "text/html",
            rawBodyBytes = rawBodyBytes,
            downloadTruncated = downloadTruncated
        )
}
