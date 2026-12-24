package com.example.engine

internal object UrlExtractionTestHelper {
    fun parseHtml(html: String, url: String): ExtractionResult =
        UrlExtractor().parseHtmlDocument(
            html = html,
            originalUrl = url,
            finalUrl = url,
            httpStatusCode = 200,
            mimeType = "text/html"
        )
}
