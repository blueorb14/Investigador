package com.example

object AppInfo {
    const val APP_NAME = "Research Hub"
    const val PUBLIC_VERSION: String = BuildConfig.PUBLIC_VERSION
    const val FULL_VERSION: String = BuildConfig.FULL_VERSION
    const val VERSION_CODE: Int = BuildConfig.VERSION_CODE
    const val REPO_OWNER: String = BuildConfig.GITHUB_OWNER
    const val REPO_NAME: String = BuildConfig.GITHUB_REPO
    const val REPO_FULL_NAME: String = "$REPO_OWNER/$REPO_NAME"
    const val REPO_URL: String = "https://github.com/$REPO_OWNER/$REPO_NAME"
    const val RHUB_FORMAT_VERSION: String = "1.0"
    const val MAX_EXTRACTED_TEXT_CHARS: Int = 50_000
    const val IS_BETA_CHANNEL: Boolean = true
}
