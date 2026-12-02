package com.hazia.medicall.ui.app

/** The screens on the gate's stack, once the device is set up and unlocked. Home is always at the bottom. */
sealed interface Screen {
    /** The open profile's own screen. */
    data object Home : Screen

    data object Settings : Screen

    /** The profiles on this device (SPEC:R110). */
    data object Profiles : Screen

    data class ProfileDetail(val ref: ProfileRef) : Screen

    /** A new profile in folder [folderId]. */
    data class NewProfile(val folderId: String) : Screen

    data object SyncFolders : Screen

    /** Joining another sync folder: the passphrase step of first run (SPEC:R110). */
    data object JoinFolder : Screen

    data object LockSettings : Screen

    data object About : Screen
}
