package io.horizontalsystems.walletkit.core.managers

import io.horizontalsystems.walletkit.ISystemInfoManager
import io.horizontalsystems.walletkit.core.ILocalStorage
import io.horizontalsystems.walletkit.core.providers.IAppConfigProvider

class ReleaseNotesManager(
        private val systemInfoManager: ISystemInfoManager,
        private val localStorage: ILocalStorage,
        appConfigProvider: IAppConfigProvider
) {

    private val currentAppVersion: String by lazy {
        systemInfoManager.appVersion
    }

    val releaseNotesUrl =
        "${appConfigProvider.releaseNotesUrl}${Version(currentAppVersion).versionForUrl}"

    fun shouldShowChangeLog(): Boolean {
        val shownForVersion = localStorage.changelogShownForAppVersion

        if (shownForVersion != null) {
            return if (Version(currentAppVersion) > Version(shownForVersion)) {
                true
            } else {
                false
            }
        }

        //its fresh install, no need to show
        updateShownAppVersion()
        return false
    }

    fun updateShownAppVersion() {
        localStorage.changelogShownForAppVersion = systemInfoManager.appVersion
    }

}

class Version(private val value: String) : Comparable<Version> {
    // Major.Minor, with a third number only for a patch release: 1.0, 1.0.1, 1.1

    private val splitted by lazy { value.split(".").map { it.toIntOrNull() ?: 0 }.toMutableList() }

    // Release notes are published under the tag of the release without a patch
    // number, so 1.0.1 shows the notes of 1.0.
    val versionForUrl by lazy {
        "${splitted.getOrElse(0) { 0 }}.${splitted.getOrElse(1) { 0 }}"
    }


    //compare only first two numbers, which stands for Major and Minor versions
    override fun compareTo(other: Version): Int {
        val maxSize = maxOf(splitted.size, other.splitted.size)
        for (i in 0 until maxSize) {
            if (i > 1) {
                // ignore last number, which stands for patch version
                return 0
            }
            val compare = splitted.getOrElse(i) { 0 }.compareTo(other.splitted.getOrElse(i) { 0 })
            if (compare != 0)
                return compare
        }
        return 0
    }
}
