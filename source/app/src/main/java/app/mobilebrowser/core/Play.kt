package app.mobilebrowser.core

/** What is wrong with Google Play on this device, in words. [code] is one of ConnectionResult's; [version] is that of Play services, null without it. */
fun playTrouble(code: Int, version: String?, store: Boolean) = when {
    version == null -> "This device has no Google Play services"
    code == 2 -> "Google Play services needs an update"
    code == 3 -> "Google Play services is turned off"
    code == 18 -> "Google Play services is updating. Try again in a minute"
    code == 9 && !store -> "Google sign-in needs the Google Play Store, and this device doesn't have it"
    code == 9 -> "This device's Google Play isn't one that Google recognizes"
    // The numbers are for whoever is asked for help.
    else -> "Google Play services isn't answering (code $code, version ${version.substringBefore(' ')})"
}

/** What the button that sets it right says, or null when only Google or the maker of the device could. */
fun playRemedy(code: Int, version: String?) = when { version == null -> null; code == 2 -> "Update"; code == 3 -> "Turn On"; else -> null }
