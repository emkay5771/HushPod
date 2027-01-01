package app.hushpod

const val GITHUB_LINK = "https://github.com/emkay5771/HushPod"
const val KOFI_LINK = "https://ko-fi.com/mendyk"
const val PRIVACY_POLICY_URL = "https://hushpod.app/privacy"
const val TERMS_OF_SERVICE_URL = "https://hushpod.app/terms"
/** Where people listen on their computer, as shown on the phone. It has to use the same server as this build. */
val LISTEN_ADDRESS = listenAddress(BuildConfig.HUSHCAST_CLOUD_URL)
const val DATA_SAFETY_URL = "https://hushpod.app/data-safety"
const val ACCOUNT_DELETION_URL = "https://hushpod.app/delete-account"

/** The web player that goes with [cloudUrl]: one for the live server, one for the test server. */
internal fun listenAddress(cloudUrl: String): String =
    if (cloudUrl.trim().trimEnd('/').equals("https://api.hushpod.app", ignoreCase = true)) "play.hushpod.app" else "beta.hushpod.app"
