package dev.modmanager.core

import teksturepako.pakku.VERSION as PAKKU_VERSION

/** Basic build info exposed to the UI without leaking Pakku types. */
object CoreInfo {
    val pakkuVersion: String get() = PAKKU_VERSION
}
