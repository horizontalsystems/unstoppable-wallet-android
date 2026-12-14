pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
        mavenLocal()
        maven { url = uri("https://jitpack.io") }
        // horizontalsystems build of the Zodl Zcash SDK (branch hs/nu8-on-8.3.0: NU8 with an
        // activation height set at runtime), until Zodl releases an SDK that knows NU8.
        // Pinned to the commit of the fork's `maven` branch that published the current
        // zcashSdk version, so the source is immutable; bump the commit together with the version.
        maven {
            url = uri("https://raw.githubusercontent.com/horizontalsystems/zodl-android-wallet-sdk/fa9dde3cb6af8eb20c55514abf99e6892cc015db/")
            content { includeGroup("com.zodl.android") }
        }
    }
}

rootProject.name = "Unstoppable"

include(":app")
include(":walletkit")
include(":walletkit-chain-zano")
include(":walletkit-chain-monero")
include(":walletkit-chain-zcash")
include(":walletkit-chain-solana")
include(":walletkit-chain-stellar")
include(":walletkit-chain-xrp")
include(":walletkit-chain-near")
include(":walletkit-chain-ton")
include(":walletkit-chain-tron")
include(":walletkit-chain-thorchain")
include(":walletkit-chain-bitcoin")
include(":walletkit-chain-evm")
include(":components:icons")
include(":components:chartview")
include(":subscriptions-core")
if (file("subscriptions-google-play").exists()) {
    include(":subscriptions-google-play")
}
include(":subscriptions-dev")
include(":subscriptions-fdroid")

include(":dapp-core")
if (file("dapp-wallet-connect").exists()) {
    include(":dapp-wallet-connect")
}
