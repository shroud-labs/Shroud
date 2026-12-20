package com.shroudlabs.shroud.feature.publish

/** [FixingChecks] only happens when the checks fail; it is shown as part of waiting for them. */
enum class PublishStep { CheckingAccess, AddingChecks, Uploading, OpeningRequest, WaitingForChecks, Merging, FixingChecks }

enum class ApkStep { Starting, Building, Collecting }

/** Why publishing or building stopped. Each maps to one plain sentence on the Publish screen. */
enum class PublishProblem {
    /** No GitHub sign-in on this phone (and no dev token). */
    NotSignedIn,
    InvalidLink,
    RepoNotFound,

    /** The Shroud GitHub App isn't installed on the repo, or the repo doesn't exist (B2). */
    AppNotInstalled,

    /** The signed-in user can't change the repo, or GitHub refused the push. */
    NoWriteAccess,

    /** A phone-only app goes into an empty repo, so nothing of the user's is overwritten. */
    RepoNotEmpty,
    RepoAlreadyUsed,
    NotConnected,
    NothingToPublish,

    /** A change is still being reviewed or fixed in Studio; its edits aren't saved. */
    ChangeInProgress,

    /** Others published since this phone last looked; Studio combines on open (P3). */
    SomeoneElseChanged,
    Offline,

    /** Rate limited or a GitHub outage. */
    GitHubBusy,
    ChecksFailed,

    /** GitHub never started a build check for the change. */
    NoChecks,
    CouldNotMerge,

    /** The repo's `ci.yml` can't be started by hand or keeps no APK. */
    NoApkBuild,
    Unexpected,
}

sealed interface PublishRun {
    data object Idle : PublishRun

    data class Working(val step: PublishStep, val checksUrl: String? = null) : PublishRun

    /** Waiting in the offline queue; it runs by itself once the phone is online. */
    data object Queued : PublishRun

    data class Published(val pullRequestUrl: String) : PublishRun

    data class Failed(val problem: PublishProblem, val checksUrl: String? = null) : PublishRun
}

sealed interface ApkRun {
    data object Idle : ApkRun

    data class Working(val step: ApkStep, val runUrl: String? = null) : ApkRun

    data class Ready(val downloadUrl: String) : ApkRun

    data class Failed(val problem: PublishProblem, val runUrl: String? = null) : ApkRun
}
